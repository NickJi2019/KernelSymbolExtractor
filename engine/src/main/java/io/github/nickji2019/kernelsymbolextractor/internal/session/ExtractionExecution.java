package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Function;
import java.util.function.Supplier;

/** Per-invocation execution owner. No shared pool, mutable fact ledger, or UI callback. */
public final class ExtractionExecution {
    private final Object lock = new Object();
    private final List<KernelSource> roots;
    private final int[] indices;
    private final SourceExecutionState[] sourceStates;
    private final long[] completedSteps;
    private final long[] totalSteps;
    private final IdentityHashMap<KernelResource, Integer> resourceSources = new IdentityHashMap<>();
    private final Set<Thread> executing = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ExtractionOptions options;
    private final ThreadFactory threads;
    private volatile ExtractionProgress snapshot;
    private Thread coordinator;
    private boolean cancelled;
    private boolean cleaning;
    private boolean restoreInterrupt;
    private boolean done;
    private long revision;
    private long units;
    private long total = -1;
    private ExtractionStage stage = ExtractionStage.QUEUED;
    private CombinedFactReport report;
    private Throwable failure;

    /** Copies root identity and original indices before any background work starts. */
    public ExtractionExecution(List<KernelSource> supplied, ExtractionOptions options) {
        this(supplied, options, action -> new Thread(action, "kse-extraction"));
    }

    ExtractionExecution(List<KernelSource> supplied, ExtractionOptions options, ThreadFactory threads) {
        this.threads = Objects.requireNonNull(threads);
        this.options = Objects.requireNonNull(options);
        ArrayList<KernelSource> unique = new ArrayList<>();
        ArrayList<Integer> first = new ArrayList<>();
        IdentityHashMap<KernelSource, Boolean> seen = new IdentityHashMap<>();
        for (int i = 0; i < supplied.size(); i++) {
            if (seen.put(supplied.get(i), true) == null) {
                unique.add(supplied.get(i)); first.add(i);
            }
        }
        roots = List.copyOf(unique);
        indices = first.stream().mapToInt(Integer::intValue).toArray();
        sourceStates = new SourceExecutionState[roots.size()];
        Arrays.fill(sourceStates, SourceExecutionState.QUEUED);
        completedSteps = new long[roots.size()]; totalSteps = new long[roots.size()];
        Arrays.fill(totalSteps, -1);
        publish(ExtractionState.RUNNING);
    }

    /** Starts the coordinator; subsequent execution failures belong to the returned handle. */
    public ExtractionTask start(Supplier<CombinedFactReport> body) {
        ExtractionTask handle = ExtractionTaskAccess.create(this);
        try {
            coordinator = Objects.requireNonNull(threads.newThread(() -> run(body)));
            coordinator.start();
        } catch (RuntimeException | OutOfMemoryError failedStart) {
            throw executionStartFailure();
        }
        return handle;
    }

    /** Runs the same lifecycle on the synchronous caller's thread. */
    public CombinedFactReport runSync(Supplier<CombinedFactReport> body) {
        coordinator = Thread.currentThread();
        run(body);
        return result();
    }

    private void run(Supplier<CombinedFactReport> body) {
        CombinedFactReport value = null;
        Throwable error = null;
        try {
            synchronized (lock) {
                executing.add(Thread.currentThread());
                if (cancelled) Thread.currentThread().interrupt();
            }
            value = body.get();
        } catch (Throwable caught) {
            error = caught;
        } finally {
            beginCleaning();
            synchronized (lock) {
                if (error == null && cancelled) error = cancelledException();
                report = value;
                failure = error;
                if (error == null) units++; // cleanup unit, never count failed cleanup
                for (int i = 0; i < sourceStates.length; i++) {
                    if (sourceStates[i] != SourceExecutionState.FINISHED)
                        sourceStates[i] = error == null ? SourceExecutionState.FINISHED : SourceExecutionState.STOPPED;
                }
                done = true;
                stage = ExtractionStage.TERMINAL;
                publish(stateOf(error));
                lock.notifyAll();
            }
            if (restoreInterrupt) Thread.currentThread().interrupt();
        }
    }

    private ExtractionState stateOf(Throwable error) {
        if (error == null) return ExtractionState.SUCCEEDED;
        if (error instanceof KernelExtractionCancelledException) return ExtractionState.CANCELLED;
        if (error instanceof KernelExtractionException known
                && known.terminalKind() == KernelExtractionTerminalKind.REJECTED)
            return ExtractionState.REJECTED;
        return ExtractionState.FAILED;
    }

    public List<KernelSource> roots() { return roots; }
    public ExtractionProgress progress() { return snapshot; }

    /** Runs independent identity groups with at most P runners; results retain input order.
     * All runners and their threads have terminated before this method returns or throws.
     */
    public <T, R> List<R> map(List<T> input, Function<T, Object> group, Function<T, R> operation) {
        IdentityHashMap<Object, List<Integer>> byIdentity = new IdentityHashMap<>();
        List<List<Integer>> groups = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            Object key = group.apply(input.get(i));
            List<Integer> indices = byIdentity.get(key);
            if (indices == null) {
                indices = new ArrayList<>(); byIdentity.put(key, indices); groups.add(indices);
            }
            indices.add(i);
        }
        int parallelism = Math.min(options.maxParallelSources(), groups.size());
        if (parallelism <= 1) {
            ArrayList<R> values = new ArrayList<>();
            for (T item : input) { check(); values.add(operation.apply(item)); }
            return values;
        }
        Object[] values = new Object[input.size()];
        Throwable[] failures = new Throwable[input.size()];
        AtomicInteger next = new AtomicInteger();
        AtomicBoolean abort = new AtomicBoolean();
        CountDownLatch finished = new CountDownLatch(parallelism);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(parallelism, parallelism, 0L,
                TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(parallelism),
                action -> Objects.requireNonNull(threads.newThread(action)), new ThreadPoolExecutor.AbortPolicy());
        Throwable submissionFailure = null;
        int submitted = 0;
        boolean interrupted = false;
        try {
            for (; submitted < parallelism; submitted++) {
                check();
                pool.execute(() -> {
                    Thread worker = Thread.currentThread();
                    try {
                        synchronized (lock) {
                            executing.add(worker);
                            if (cancelled || abort.get()) worker.interrupt();
                        }
                        int groupIndex;
                        while (!abort.get() && (groupIndex = next.getAndIncrement()) < groups.size()) {
                            for (int index : groups.get(groupIndex)) {
                                if (abort.get()) break;
                                try {
                                    check();
                                    values[index] = operation.apply(input.get(index));
                                } catch (Throwable failure) {
                                    failures[index] = failure;
                                    abort.set(true);
                                    interruptWorkers();
                                    break;
                                }
                            }
                        }
                    } finally {
                        synchronized (lock) { executing.remove(worker); }
                        finished.countDown();
                    }
                });
            }
        } catch (RuntimeException | Error startup) {
            submissionFailure = startup instanceof KernelExtractionCancelledException
                    ? startup : executionStartFailure();
            abort.set(true);
            interruptWorkers();
        } finally {
            for (int i = submitted; i < parallelism; i++) finished.countDown();
            pool.shutdown();
            boolean waiting = true;
            while (waiting) {
                try { finished.await(); waiting = false; }
                catch (InterruptedException stopped) {
                    interrupted = true;
                    cancel();
                    abort.set(true);
                }
            }
            waiting = true;
            while (waiting) {
                try { pool.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS); waiting = false; }
                catch (InterruptedException stopped) { interrupted = true; cancel(); }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
        Throwable failure = submissionFailure;
        for (Throwable candidate : failures)
            if (candidate != null && (failure == null || priority(candidate) > priority(failure)))
                failure = candidate;
        if (failure != null) {
            for (Throwable observed : failures)
                if (observed != null && observed != failure && priority(observed) > 1)
                    failure.addSuppressed(observed);
        }
        if (failure instanceof Error fatal) throw fatal;
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure != null) throw new IllegalStateException("analysis.worker_failed", failure);
        check();
        ArrayList<R> result = new ArrayList<>(values.length);
        for (Object value : values) {
            @SuppressWarnings("unchecked") R typed = (R) value;
            result.add(typed);
        }
        return result;
    }

    private void interruptWorkers() {
        synchronized (lock) {
            for (Thread thread : executing)
                if (thread != coordinator && thread != Thread.currentThread()) thread.interrupt();
        }
    }

    private static int priority(Throwable failure) {
        if (failure instanceof Error) return 4;
        if (failure instanceof KernelExtractionCancelledException) return 1;
        if (failure instanceof KernelExtractionException known && known.phase() == KernelExtractionPhase.CLEANUP)
            return 3;
        if (failure instanceof AnalyzerOutcomeException wrapped) {
            if (wrapped.outcome instanceof ExtractionOutcome.Cancelled<?>) return 1;
            if (wrapped.outcome instanceof ExtractionOutcome.Failed<?> failed && failed.stage() == FailureStage.CLEANUP)
                return 3;
        }
        return 2;
    }

    public void check() {
        synchronized (lock) {
            if (cancelled || Thread.currentThread().isInterrupted()) throw cancelledException();
        }
    }

    /** Resolve original slots once and publish one snapshot for all roots skipped without I/O. */
    public List<Integer> selectedRoots(List<SourceSelection.Root> plan) {
        synchronized (lock) {
            check();
            List<Integer> selected = new ArrayList<>();
            for (var root : plan) {
                if (root.getNeeds().isEmpty()) {
                    sourceStates[root.getOrdinal()] = SourceExecutionState.FINISHED;
                    units++;
                } else {
                    selected.add(root.getOrdinal());
                }
            }
            if (selected.size() != roots.size()) {
                stage = ExtractionStage.PREPARING;
                publish(ExtractionState.RUNNING);
            }
            return selected;
        }
    }

    public void preparing(int index) {
        synchronized (lock) {
            stage = ExtractionStage.PREPARING;
            sourceStates[index] = SourceExecutionState.PREPARING;
            publish(ExtractionState.RUNNING);
        }
    }

    public void prepared(int index, PreparedResources owner) {
        synchronized (lock) {
            for (KernelResource resource : owner.resources()) {
                resourceSources.put(resource, index);
                if (resource instanceof Arm64Image image)
                    for (KernelResource child : PreparedResourcesAccess.embeddedKallsymsTables(image))
                        resourceSources.put(child, index);
            }
            sourceStates[index] = SourceExecutionState.READY;
            units++;
            publish(ExtractionState.RUNNING);
        }
    }

    public int sourceIndex(KernelResource resource) { return resourceSources.getOrDefault(resource, -1); }

    /** Seals a fixed denominator, including final merge and cleanup. Negative indices are shared steps. */
    public void plan(List<Integer> stepSources) {
        synchronized (lock) {
            Arrays.fill(totalSteps, 0);
            for (int index : stepSources) if (index >= 0) totalSteps[index]++;
            total = roots.size() + stepSources.size() + 2L;
            for (int i = 0; i < roots.size(); i++)
                sourceStates[i] = totalSteps[i] == 0 ? SourceExecutionState.FINISHED : SourceExecutionState.READY;
            stage = ExtractionStage.ANALYZING;
            publish(ExtractionState.RUNNING);
        }
    }

    public void stepStarted(int index) {
        check();
        synchronized (lock) {
            if (index >= 0) sourceStates[index] = SourceExecutionState.ANALYZING;
            publish(ExtractionState.RUNNING);
        }
    }

    public void stepFinished(int index) {
        synchronized (lock) {
            units++;
            if (index >= 0) {
                completedSteps[index]++;
                sourceStates[index] = completedSteps[index] == totalSteps[index]
                        ? SourceExecutionState.FINISHED : SourceExecutionState.READY;
            }
            publish(ExtractionState.RUNNING);
        }
    }

    public void reconciling() {
        check();
        synchronized (lock) { stage = ExtractionStage.RECONCILING; publish(ExtractionState.RUNNING); }
    }

    public void merged() {
        synchronized (lock) { units++; publish(ExtractionState.RUNNING); }
    }

    /** Prevents further cancellation interrupts while cleanup is closing owned resources. */
    public void beginCleaning() {
        synchronized (lock) {
            if (cleaning) return;
            cleaning = true;
            executing.remove(Thread.currentThread());
            restoreInterrupt |= Thread.interrupted();
            stage = ExtractionStage.CLEANING;
            publish(ExtractionState.RUNNING);
        }
    }

    public boolean cancel() {
        synchronized (lock) {
            if (done || cancelled) return false;
            cancelled = true;
            for (Thread thread : executing) thread.interrupt();
            publish(ExtractionState.RUNNING);
            lock.notifyAll();
            return true;
        }
    }

    private void rejectSelfWait() {
        if (!done && (Thread.currentThread() == coordinator || executing.contains(Thread.currentThread())))
            throw new IllegalStateException("task.self_wait");
    }

    public CombinedFactReport await() throws InterruptedException {
        synchronized (lock) {
            rejectSelfWait();
            if (Thread.interrupted()) throw new InterruptedException();
            while (!done) lock.wait();
            return result();
        }
    }

    public void close() {
        boolean interrupted = false;
        synchronized (lock) {
            rejectSelfWait();
            cancel();
            while (!done) {
                try { lock.wait(); } catch (InterruptedException waitInterrupted) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
            if (failure instanceof KernelExtractionException known && known.phase() == KernelExtractionPhase.CLEANUP)
                throw copy(known);
        }
    }

    private CombinedFactReport result() {
        if (failure instanceof KernelExtractionException known) throw copy(known);
        if (failure instanceof KernelExtractionCancelledException stopped)
            throw new KernelExtractionCancelledException(stopped.phase(), stopped.reason());
        if (failure instanceof Error fatal) throw fatal;
        if (failure != null)
            throw new KernelExtractionException(KernelExtractionPhase.ANALYSIS, KernelExtractionTerminalKind.FAILED,
                    "analysis.failed", "analysis.unexpected_failure", FailureStage.COORDINATION.name(), failure);
        return report;
    }

    private static KernelExtractionException copy(KernelExtractionException source) {
        KernelExtractionException copy = new KernelExtractionException(source.phase(), source.terminalKind(),
                source.code(), source.detailCode(), source.stage(), source.getCause());
        for (Throwable suppressed : source.getSuppressed()) copy.addSuppressed(suppressed);
        return copy;
    }

    private KernelExtractionCancelledException cancelledException() {
        return new KernelExtractionCancelledException(
                stage == ExtractionStage.QUEUED || stage == ExtractionStage.PREPARING
                        ? KernelExtractionPhase.PREPARATION : KernelExtractionPhase.ANALYSIS,
                CancellationReason.CALLER_REQUEST);
    }

    public static KernelExtractionException executionStartFailure() {
        return new KernelExtractionException(KernelExtractionPhase.ANALYSIS, KernelExtractionTerminalKind.FAILED,
                "resource.failed", "resource.execution_start_failed", FailureStage.RESOURCE.name(), null);
    }

    private void publish(ExtractionState state) {
        ArrayList<SourceProgress> values = new ArrayList<>(roots.size());
        for (int i = 0; i < roots.size(); i++)
            values.add(new SourceProgress(indices[i], roots.get(i).kind(), sourceStates[i], completedSteps[i],
                    totalSteps[i] < 0 ? OptionalLong.empty() : OptionalLong.of(totalSteps[i])));
        snapshot = new ExtractionProgress(revision++, state, stage, cancelled, units,
                total < 0 ? OptionalLong.empty() : OptionalLong.of(total), values);
    }
}
