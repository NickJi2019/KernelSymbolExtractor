package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Blocking coordination of caller-selected providers with one final fact projection. */
public final class KernelAnalyzer {
    KernelAnalyzer() {}

    public ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        if (request == null || calls == null) return rejected("request.invalid");
        List<ProviderCall<?>> owned;
        try { owned = List.copyOf(calls); }
        catch (RuntimeException invalid) { return rejected("request.invalid"); }
        if (request.queries().stream().anyMatch(FactQuery.InitializedObject.class::isInstance)) {
            int staticIndex = -1;
            for (int index = 0; index < owned.size(); index++)
                if (owned.get(index).input() instanceof StaticDataInput.AndroidBootForAnalysis) {
                    if (staticIndex != -1 || index != owned.size() - 1)
                        return rejected("static.call_order_invalid");
                    staticIndex = index;
                }
            if (staticIndex >= 0) return analyzeObjects(request, owned, staticIndex);
        }
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        if (owned.isEmpty()) return complete(request, List.of());

        ArrayList<Group> groups = new ArrayList<>();
        IdentityHashMap<Object, Group> bySource = new IdentityHashMap<>();
        for (int index = 0; index < owned.size(); index++) {
            ProviderCall<?> call = owned.get(index);
            Object source = sourceOf(call.input());
            Group group = source == null ? null : bySource.get(source);
            if (group == null) {
                group = new Group();
                groups.add(group);
                if (source != null) bySource.put(source, group);
            }
            group.calls.add(new IndexedCall(index, call));
        }

        ExecutorService pool;
        try { pool = Executors.newFixedThreadPool(Math.min(groups.size(),
                Math.max(1, Runtime.getRuntime().availableProcessors()))); }
        catch (RuntimeException failed) { return failed(FailureStage.COORDINATION, "analysis.worker_start"); }
        ExtractionOutcome<CombinedFactReport> result;
        boolean interrupted = false;
        try {
            List<Callable<List<AttemptResult>>> tasks = new ArrayList<>();
            for (Group group : groups) tasks.add(() -> runGroup(request, group));
            List<Future<List<AttemptResult>>> futures = pool.invokeAll(tasks);
            ArrayList<AttemptResult> gathered = new ArrayList<>();
            for (Future<List<AttemptResult>> future : futures) gathered.addAll(future.get());
            gathered.sort(Comparator.comparingInt(AttemptResult::ordinal));
            result = complete(request, gathered);
        } catch (InterruptedException stop) {
            interrupted = true;
            pool.shutdownNow();
            result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (ExecutionException failed) {
            pool.shutdownNow();
            Throwable cause = failed.getCause();
            if (cause instanceof ProviderCancelled)
                result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            else if (cause instanceof ProviderHardFailure hard)
                result = new ExtractionOutcome.Failed<>(hard.stage, hard.failure);
            else result = failed(FailureStage.COORDINATION, "analysis.worker_failed");
        } catch (RuntimeException failed) {
            pool.shutdownNow();
            result = failed(FailureStage.COORDINATION, "analysis.worker_failed");
        }
        pool.shutdown();
        for (;;) {
            try {
                pool.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
                break;
            } catch (InterruptedException stop) {
                interrupted = true;
                pool.shutdownNow();
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        return interrupted && !(result instanceof ExtractionOutcome.Failed<?>)
                ? new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST) : result;
    }

    private ExtractionOutcome<CombinedFactReport> analyzeObjects(AnalysisRequest request,
            List<ProviderCall<?>> calls, int staticIndex) {
        for (FactQuery<?> query : request.queries()) {
            if (!(query instanceof FactQuery.InitializedObject object)) continue;
            long layouts = request.queries().stream().filter(q -> q instanceof FactQuery.StructLayout layout
                    && layout.key().equals(object.key() + ".layout")
                    && layout.typeName().equals(object.typeName())
                    && layout.verification().equals(object.verification())).count();
            long symbols = request.queries().stream().filter(q -> q instanceof FactQuery.SymbolLookup symbol
                    && symbol.key().equals(object.key() + ".symbol")
                    && symbol.symbolName().equals(object.symbolName())
                    && symbol.addressSpace() == AddressSpace.TEXT_RELATIVE
                    && symbol.filter().equals(SymbolFilter.any())
                    && symbol.verification().equals(object.verification())).count();
            if (layouts != 1 || symbols != 1) return rejected("object.dependencies_required");
        }
        ExtractionOutcome<CombinedFactReport> prior = analyze(request, calls.subList(0, staticIndex));
        if (!(prior instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)) return prior;
        StaticDataInput.AndroidBootForAnalysis input =
                (StaticDataInput.AndroidBootForAnalysis) calls.get(staticIndex).input();
        StaticDataInput.AndroidBootWithFacts bound = new StaticDataInput.AndroidBootWithFacts(
                input.source(), input.textImageOffset(), completed.report());
        ExtractionOutcome<ProviderFactReport> data;
        try {
            data = extractBoundStaticData(calls.get(staticIndex), request, bound);
        } catch (RuntimeException invalid) {
            return failed(FailureStage.COORDINATION, "analysis.provider_failed");
        }
        if (data instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (data instanceof ExtractionOutcome.Failed<ProviderFactReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        if (data instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled)
            return new ExtractionOutcome.Cancelled<>(cancelled.reason());
        ProviderFactReport report = ((ExtractionOutcome.Completed<ProviderFactReport>) data).report();
        ArrayList<ProviderAttempt> attempts = new ArrayList<>(completed.report().attempts());
        attempts.add(new ProviderAttempt.Completed(staticIndex, report.direct().provider()));
        try {
            return new ExtractionOutcome.Completed<>(new CombinedFactReport(request,
                    completed.report().producer(), attempts));
        } catch (RuntimeException invalid) {
            return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
        }
    }

    private static ExtractionOutcome<ProviderFactReport> extractBoundStaticData(
            ProviderCall<?> call, AnalysisRequest request, StaticDataInput.AndroidBootWithFacts input) {
        if (call.kind() != ProviderKind.STATIC_DATA)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("static.provider_kind_invalid")));
        @SuppressWarnings("unchecked")
        KernelEvidenceProvider<StaticDataInput> provider =
                (KernelEvidenceProvider<StaticDataInput>) call.provider();
        return provider.extract(request, input);
    }

    private List<AttemptResult> runGroup(AnalysisRequest request, Group group) {
        ArrayList<AttemptResult> results = new ArrayList<>();
        for (IndexedCall indexed : group.calls) {
            if (Thread.currentThread().isInterrupted()) throw new ProviderCancelled();
            ProviderCall<?> call = indexed.call;
            boolean applicable = AnalysisRequestAdapter.toLegacy(request).facts().stream()
                    .flatMap(fact -> fact.probes().stream())
                    .anyMatch(probe -> ProviderProbeCatalog.accepts(call.kind(), probe));
            if (!applicable) {
                results.add(stopped(indexed, ProviderAttempt.State.SKIPPED,
                        new StableCode("analysis.no_matching_query")));
                continue;
            }
            ExtractionOutcome<ProviderFactReport> outcome = call.extract(request);
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed) {
                ProviderFactReport report = completed.report();
                if (!request.equals(report.request()) || call.kind() != report.direct().provider().kind())
                    throw new IllegalStateException("provider report contract");
                results.add(new AttemptResult(indexed.ordinal,
                        new ProviderAttempt.Completed(indexed.ordinal, report.direct().provider()),
                        report.producer()));
            } else if (outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected) {
                results.add(stopped(indexed, ProviderAttempt.State.REJECTED,
                        rejected.failure().detailCode()));
            } else if (outcome instanceof ExtractionOutcome.Failed<ProviderFactReport> failed) {
                if (failed.stage() == FailureStage.CLEANUP || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                    throw new ProviderHardFailure(failed.stage(), failed.failure());
                results.add(stopped(indexed, ProviderAttempt.State.FAILED,
                        failed.failure().detailCode()));
            } else if (outcome instanceof ExtractionOutcome.Cancelled<ProviderFactReport>) {
                throw new ProviderCancelled();
            }
        }
        return results;
    }

    private ExtractionOutcome<CombinedFactReport> complete(AnalysisRequest request,
            List<AttemptResult> gathered) {
        try {
            ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                    KernelAnalyzer.class.getClassLoader());
            ArrayList<ProviderAttempt> attempts = new ArrayList<>();
            IdentityHashMap<ProviderReport, Boolean> seenReports = new IdentityHashMap<>();
            for (AttemptResult item : gathered) {
                if (item.producer != null && !item.producer.equals(producer))
                    return rejected("producer.mismatch");
                if (item.attempt instanceof ProviderAttempt.Completed completed
                        && seenReports.put(completed.report(), true) != null)
                    return failed(FailureStage.RECONCILIATION, "analysis.duplicate_report");
                attempts.add(item.attempt);
            }
            return new ExtractionOutcome.Completed<>(new CombinedFactReport(request, producer, attempts));
        } catch (RuntimeException invalid) {
            return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
        }
    }

    private static Object sourceOf(Object input) {
        if (input instanceof SymbolInput symbols) return symbols.source();
        if (input instanceof StaticDataInput data) return data.source();
        if (input instanceof CodeInput.Arm64Image image) return image.source();
        if (input instanceof CodeInput.AndroidBoot boot) return boot.source();
        return null;
    }

    private static AttemptResult stopped(IndexedCall indexed, ProviderAttempt.State state,
            StableCode reason) {
        return new AttemptResult(indexed.ordinal, new ProviderAttempt.Stopped(
                indexed.ordinal, indexed.call.kind(), state, reason), null);
    }

    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage, new ExtractionFailure(
                new StableCode("analysis.failed"), new StableCode(detail)));
    }

    private record IndexedCall(int ordinal, ProviderCall<?> call) {}
    private record AttemptResult(int ordinal, ProviderAttempt attempt, ExtractorBuildIdentity producer) {}
    private static final class Group { final List<IndexedCall> calls = new ArrayList<>(); }
    private static final class ProviderCancelled extends RuntimeException {}
    private static final class ProviderHardFailure extends RuntimeException {
        final FailureStage stage;
        final ExtractionFailure failure;
        ProviderHardFailure(FailureStage stage, ExtractionFailure failure) {
            this.stage = stage;
            this.failure = failure;
        }
    }
}
