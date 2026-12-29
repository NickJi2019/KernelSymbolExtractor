package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionResourceScope;

import java.util.ArrayList;
import java.util.List;


/** One caller snapshot and the execution that owns its prepared roots. */
record OwnedExtraction(ExtractionExecution execution, List<FactQuery<?>> queries) {
    @FunctionalInterface
    interface RootPreparation {
        PreparationOutcome prepare(PreparedSelection selection, int index, KernelSource source);
    }

    static OwnedExtraction snapshot(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        ModelSupport.require(options, "options");
        if (sources == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "sources");
        if (queries == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "queries");
        if (sources.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sources");
        if (queries.length == 0)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
        ArrayList<KernelSource> rootSnapshot = new ArrayList<>(sources.size());
        for (Object source : sources) {
            if (!(source instanceof KernelSource typed))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_ELEMENT, "source");
            rootSnapshot.add(typed);
        }
        ArrayList<FactQuery<?>> querySnapshot = new ArrayList<>(queries.length);
        for (Object query : queries) {
            if (!(query instanceof FactQuery<?> typed))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_ELEMENT, "query");
            if (!querySnapshot.contains(typed)) querySnapshot.add(typed);
        }
        if (querySnapshot.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
        if (Thread.currentThread().isInterrupted())
            throw new KernelExtractionCancelledException(
                    KernelExtractionPhase.PREPARATION, CancellationReason.CALLER_REQUEST);

        return new OwnedExtraction(new ExtractionExecution(rootSnapshot, options), List.copyOf(querySnapshot));
    }

    private static RuntimeException preparationFailure(PreparationOutcome prepared) {
        if (prepared instanceof PreparationOutcome.Rejected rejected)
            return new KernelExtractionException(KernelExtractionPhase.PREPARATION,
                    KernelExtractionTerminalKind.REJECTED, rejected.failure().code().value(),
                    rejected.failure().detailCode().value(), rejected.stage().name(), null);
        if (prepared instanceof PreparationOutcome.Failed failed)
            return new KernelExtractionException(failed.stage() == FailureStage.CLEANUP
                    ? KernelExtractionPhase.CLEANUP : KernelExtractionPhase.PREPARATION,
                    KernelExtractionTerminalKind.FAILED, failed.failure().code().value(),
                    failed.failure().detailCode().value(), failed.stage().name(), null);
        return new KernelExtractionCancelledException(KernelExtractionPhase.PREPARATION,
                ((PreparationOutcome.Cancelled) prepared).reason());
    }

    /** Moving planning before I/O must preserve the analyzer's typed failure and cancellation. */
    private static PreparedSelection planOwned(
            ExtractionExecution execution, AnalysisRequest request, CodeRuleSet rules) {
        execution.check();
        try {
            return PreparedSelection.plan(execution.roots(), request, rules);
        } catch (RuntimeException | OutOfMemoryError failure) {
            execution.check();
            boolean allocation = failure instanceof OutOfMemoryError;
            throw new KernelExtractionException(
                    KernelExtractionPhase.ANALYSIS, KernelExtractionTerminalKind.FAILED,
                    "analysis.failed", allocation ? "resource.allocation_failed" : "analysis.failed",
                    (allocation ? FailureStage.RESOURCE : FailureStage.COORDINATION).name(), null);
        }
    }

    CombinedFactReport run(CodeRuleSet rules, AnalysisBindings bindings,
            ClassLoader identityLoader, RootPreparation preparation) {
        List<KernelSource> rootSnapshot = execution.roots();
        CombinedFactReport report = null;
        RuntimeException terminal = null;
        ExtractionResourceScope scope = new ExtractionResourceScope();
        try {
          try {
            AnalysisRequest request = new AnalysisRequest(queries);
            ArrayList<KernelResource> resources = new ArrayList<>();
            PreparedSelection selection = planOwned(execution, request, rules);
            PreparationOutcome[] preparedSlots = new PreparationOutcome[rootSnapshot.size()];
            List<Integer> rootIndices = execution.selectedRoots(selection.getRoots());
            try {
                execution.map(rootIndices, i -> KernelSourceAccess.identity(rootSnapshot.get(i)), i -> {
                    execution.preparing(i);
                    PreparationOutcome prepared = preparation.prepare(selection, i, rootSnapshot.get(i));
                    preparedSlots[i] = prepared;
                    if (prepared instanceof PreparationOutcome.Ready ready) {
                        execution.prepared(i, ready.resources());
                    } else {
                        throw preparationFailure(prepared);
                    }
                    return prepared;
                });
            } finally {
                // map has joined all producers, including those interrupted after producing Ready.
                Throwable registrationFailure = null;
                for (PreparationOutcome prepared : preparedSlots) {
                    if (prepared instanceof PreparationOutcome.Ready ready) {
                        try { scope.own(ready.resources()); }
                        catch (RuntimeException | Error failure) {
                            // own closes a rejected owner; continue transferring every remaining slot.
                            if (registrationFailure == null) registrationFailure = failure;
                            else if (failure != registrationFailure) registrationFailure.addSuppressed(failure);
                        }
                    }
                }
                if (registrationFailure instanceof Error fatal) throw fatal;
                if (registrationFailure instanceof RuntimeException failed) throw failed;
            }
            for (int index : rootIndices) {
                PreparedResources owner = ((PreparationOutcome.Ready) preparedSlots[index]).resources();
                resources.addAll(owner.resources());
                selection.recordPreparation(index, owner);
            }
            if (terminal == null) {
                ExtractionOutcome<CombinedFactReport> analyzed =
                        new AnalysisCoordinator(rules, bindings, identityLoader)
                                .analyzePrepared(
                                        request,
                                        resources,
                                        java.util.Map.of(),
                                        java.util.Map.of(),
                                        List.of(),
                                        List.of(), execution, selection);
                if (analyzed instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
                    report = completed.report();
                    execution.merged();
                } else if (analyzed
                        instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected) {
                    terminal =
                            new KernelExtractionException(
                                    KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.REJECTED,
                                    rejected.failure().code().value(),
                                    rejected.failure().detailCode().value(),
                                    rejected.stage().name(),
                                    null);
                } else if (analyzed
                        instanceof ExtractionOutcome.Failed<CombinedFactReport> failed) {
                    terminal =
                            new KernelExtractionException(
                                    failed.stage() == FailureStage.CLEANUP
                                            ? KernelExtractionPhase.CLEANUP
                                            : KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.FAILED,
                                    failed.failure().code().value(),
                                    failed.failure().detailCode().value(),
                                    failed.stage().name(),
                                    null);
                } else if (analyzed
                        instanceof ExtractionOutcome.Cancelled<CombinedFactReport> cancelled) {
                    terminal =
                            new KernelExtractionCancelledException(
                                    KernelExtractionPhase.ANALYSIS, cancelled.reason());
                }
            }
          } finally {
            execution.beginCleaning();
            scope.close();
          }
        } catch (Error fatal) {
            for (Throwable cleanup : scope.closeFailures())
                if (cleanup != fatal) fatal.addSuppressed(cleanup);
            throw fatal;
        } catch (RuntimeException failure) {
            terminal =
                    failure instanceof KernelExtractionException
                                    || failure instanceof KernelExtractionCancelledException
                            ? failure
                            : new KernelExtractionException(
                                    KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.FAILED,
                                    "analysis.failed",
                                    "analysis.unexpected_failure",
                                    FailureStage.COORDINATION.name(),
                                    failure);
        }
        // Resource cleanup has completed before either report or hard terminal is exposed.
        // Scope cleanup records all owner failures so cleanup retains the library's established
        // cleanup-priority behavior instead of JLS body-exception priority.
        if (!scope.closeFailures().isEmpty()) {
            Throwable first = scope.closeFailures().get(0);
            KernelExtractionException cleanup =
                    new KernelExtractionException(
                            KernelExtractionPhase.CLEANUP,
                            KernelExtractionTerminalKind.FAILED,
                            "cleanup.failed",
                            "resource.cleanup_failed",
                            FailureStage.CLEANUP.name(),
                            first);
            for (int index = 1; index < scope.closeFailures().size(); index++)
                cleanup.addSuppressed(scope.closeFailures().get(index));
            if (terminal != null) cleanup.addSuppressed(terminal);
            throw cleanup;
        }
        if (terminal != null) throw terminal;
        return report;
    }
}
