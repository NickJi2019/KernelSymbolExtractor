package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** One blocking call that runs independent built-in providers and groups equal values. */
public final class AndroidKernelRecognizer {
    private AndroidKernelRecognizer() {}

    public static ExtractionOutcome<RecognitionReport> recognize(
            ExtractionRequestSet request, List<RecognitionCall> calls) {
        StableCode invalid = EngineBridge.validateRecognitionRequest(request);
        if (invalid != null) return rejected(invalid);
        if (calls == null) return rejected(new StableCode("request.invalid"));
        List<RecognitionCall> owned;
        try { owned = List.copyOf(calls); }
        catch (RuntimeException invalidCalls) { return rejected(new StableCode("request.invalid")); }
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);

        ArrayList<WorkGroup> groups = new ArrayList<>();
        for (int ordinal = 0; ordinal < owned.size(); ordinal++) {
            RecognitionCall call = owned.get(ordinal);
            Object source = sourceOf(call);
            WorkGroup target = null;
            if (source != null) for (WorkGroup group : groups) if (group.source == source) {
                target = group; break;
            }
            if (target == null) { target = new WorkGroup(source); groups.add(target); }
            target.calls.add(new IndexedCall(ordinal, call));
        }
        if (groups.isEmpty()) return EngineBridge.reconcileCandidates(request, List.of());

        int workers = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), groups.size()));
        ExecutorService pool;
        try { pool = Executors.newFixedThreadPool(workers); }
        catch (RuntimeException startFailure) { return failed("recognition.worker_start"); }
        ExtractionOutcome<RecognitionReport> result;
        boolean interrupted = false;
        try {
            List<Callable<List<ProviderAttempt>>> tasks = new ArrayList<>();
            for (WorkGroup group : groups) tasks.add(() -> runGroup(request, group));
            List<Future<List<ProviderAttempt>>> futures = pool.invokeAll(tasks);
            ArrayList<ProviderAttempt> attempts = new ArrayList<>();
            for (Future<List<ProviderAttempt>> future : futures) attempts.addAll(future.get());
            attempts.sort(Comparator.comparingInt(ProviderAttempt::callOrdinal));
            result = EngineBridge.reconcileCandidates(request, attempts);
        } catch (InterruptedException stop) {
            interrupted = true;
            pool.shutdownNow();
            result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (ExecutionException failure) {
            pool.shutdownNow();
            result = failure.getCause() instanceof WorkerFailure worker
                    ? failed(worker.stage, worker.detail) : failed("recognition.worker_failed");
        } catch (RuntimeException failure) {
            pool.shutdownNow();
            result = failed("recognition.worker_failed");
        }
        pool.shutdown();
        boolean cleanupInterrupted = interrupted;
        for (;;) {
            try {
                if (!pool.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS))
                    result = failed("recognition.cleanup_failed");
                break;
            } catch (InterruptedException stop) {
                cleanupInterrupted = true;
                pool.shutdownNow();
            }
        }
        if (cleanupInterrupted) Thread.currentThread().interrupt();
        return cleanupInterrupted && !(result instanceof ExtractionOutcome.Failed<?>)
                ? new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST) : result;
    }

    private static List<ProviderAttempt> runGroup(ExtractionRequestSet request, WorkGroup group) {
        ArrayList<ProviderAttempt> attempts = new ArrayList<>();
        for (IndexedCall entry : group.calls) {
            RecognitionCall call = entry.call;
            boolean applicable = request.facts().stream().flatMap(fact -> fact.probes().stream())
                    .anyMatch(probe -> ProviderProbeCatalog.accepts(call.kind(), probe));
            if (!applicable) {
                attempts.add(new ProviderAttempt.Stopped(entry.ordinal, call.kind(),
                        ProviderAttempt.State.SKIPPED, new StableCode("recognition.no_matching_probe")));
                continue;
            }
            ExtractionOutcome<? extends ProviderExtractionReport> outcome;
            if (call instanceof RecognitionCall.Btf btf)
                outcome = new AndroidBtfProvider().extract(request, btf.materials());
            else if (call instanceof RecognitionCall.Symbols symbols)
                outcome = new AndroidSymbolProvider().extract(request, symbols.input());
            else throw new IllegalStateException("Unknown recognition call");
            if (outcome instanceof ExtractionOutcome.Completed<?> completed) {
                ProviderExtractionReport report = (ProviderExtractionReport) completed.report();
                if (report.provider().kind() != call.kind() || !report.request().equals(request))
                    throw new IllegalStateException("Provider report contract violation");
                attempts.add(new ProviderAttempt.Completed(entry.ordinal, report.provider()));
            } else if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
                attempts.add(new ProviderAttempt.Stopped(entry.ordinal, call.kind(),
                        ProviderAttempt.State.REJECTED, rejected.failure().detailCode()));
            } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
                if (failed.stage() == FailureStage.CLEANUP
                        || failed.stage() == FailureStage.INTERNAL_INVARIANT
                        || failed.failure().detailCode().value().equals("input.source_contract"))
                    throw new WorkerFailure(failed.stage(), failed.failure().detailCode().value());
                attempts.add(new ProviderAttempt.Stopped(entry.ordinal, call.kind(),
                        ProviderAttempt.State.FAILED, failed.failure().detailCode()));
            } else if (outcome instanceof ExtractionOutcome.Cancelled<?>) {
                attempts.add(new ProviderAttempt.Stopped(entry.ordinal, call.kind(),
                        ProviderAttempt.State.CANCELLED, new StableCode("recognition.provider_cancelled")));
            } else throw new IllegalStateException("Unknown provider outcome");
        }
        return attempts;
    }

    private static Object sourceOf(RecognitionCall call) {
        if (call instanceof RecognitionCall.Symbols symbols) return symbols.input().source();
        return null;
    }

    private static ExtractionOutcome<RecognitionReport> rejected(StableCode detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), detail));
    }
    private static ExtractionOutcome<RecognitionReport> failed(String detail) {
        return failed(FailureStage.COORDINATION, detail);
    }
    private static ExtractionOutcome<RecognitionReport> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage,
                new ExtractionFailure(new StableCode("recognition.failed"), new StableCode(detail)));
    }
    private static final class WorkerFailure extends RuntimeException {
        final FailureStage stage;
        final String detail;
        WorkerFailure(FailureStage stage, String detail) { this.stage = stage; this.detail = detail; }
    }
    private record IndexedCall(int ordinal, RecognitionCall call) {}
    private static final class WorkGroup {
        final Object source;
        final List<IndexedCall> calls = new ArrayList<>();
        WorkGroup(Object source) { this.source = source; }
    }
}
