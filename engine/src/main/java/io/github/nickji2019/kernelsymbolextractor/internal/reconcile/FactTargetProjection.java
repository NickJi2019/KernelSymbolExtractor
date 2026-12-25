package io.github.nickji2019.kernelsymbolextractor.internal.reconcile;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReportProjectionBridge;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveredCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence;
import io.github.nickji2019.kernelsymbolextractor.api.internal.QuerySemantics;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.*;
import java.util.stream.Collectors;

/** Pure provider/query normalization followed by the existing report graph reconciler. */
public final class FactTargetProjection {
    public static final class VerificationUnavailable extends RuntimeException {}
    private FactTargetProjection() {}
    public static CombinedFactReport project(AnalysisRequest target, ExtractorBuildIdentity producer,
            List<FactReport> reports) {
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> results = new LinkedHashMap<>();
        for (FactQuery<?> query : target.queries()) {
            checkMergeInterrupted();
            results.put(query, projectOne(query, producer, reports));
        }
        return CombinedFactReportProjectionBridge.project(target, producer, results, List.of(), List.of());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static FactResult<?> projectOne(FactQuery query, ExtractorBuildIdentity producer,
            List<FactReport> reports) {
        AnalysisRequest request = AnalysisRequest.of(query);
        ArrayList<FactReport> normalized = new ArrayList<>();
        for (FactReport report : reports) for (FactQuery<?> original : report.request().queries()) {
            if (!QuerySemantics.sameFact(query, original)) continue;
            FactResult<?> filtered = filter(query, original, report.result((FactQuery) original));
            if (filtered != null) normalized.add(CombinedFactReportProjectionBridge.project(request,
                    producer, Map.of(query, filtered), List.of(), List.of()));
        }
        if (normalized.isEmpty()) return new FactResult(FactState.NO_CANDIDATE, false, List.of(),
                List.of(new FactAttempt.NoInput(query, new StableCode("merge.no_compatible_evidence"))), List.of());
        return CombinedFactReport.merge(request, producer, normalized).result(query);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static FactResult<?> filter(FactQuery query, FactQuery<?> original, FactResult<?> input) {
        ArrayList<FactAttempt> attempts = new ArrayList<>();
        ArrayList<RecoveredCandidate> recovered = new ArrayList<>();
        ArrayList<ValueCandidate<FactValue>> candidates = new ArrayList<>();
        boolean excluded = false;
        for (FactAttempt attempt : input.attempts()) {
            ProviderKind provider = provider(attempt);
            if (provider != null && !query.providers().allows(provider)) { excluded = true; continue; }
            if (attempt instanceof FactAttempt.FromSource from)
                attempts.add(new FactAttempt.FromSource(query, from.source(), from.state(), from.reason(),
                        from.viewProvenance(), from.codeRule()));
            else if (attempt instanceof FactAttempt.FromProvider from)
                attempts.add(new FactAttempt.FromProvider(query, from.provider(), from.state(), from.reason(), from.codeRule()));
            else if (original.equals(query)) attempts.add(new FactAttempt.NoInput(query, attempt.reason()));
        }
        for (ValueCandidate<?> candidate : input.candidates()) {
            List<FactEvidence> evidence = candidate.evidence().stream()
                    .filter(item -> query.providers().allows(item.providerKind())).collect(Collectors.toList());
            excluded |= evidence.size() != candidate.evidence().size();
            if (evidence.isEmpty()) continue;
            candidates.add(new ValueCandidate<>(candidate.value(),
                    io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(evidence),
                    io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.satisfies(query, evidence), evidence));
        }
        for (RecoveredCandidate<?> item : input.recoveredCandidates()) {
            if (query.providers().allows(item.evidence().providerKind()))
                recovered.add(new RecoveredCandidate(query, item.value(), item.evidence(), item.damage()));
            else excluded = true;
        }
        // An exactly matching executed terminal remains meaningful even without a candidate or
        // an attempt (including FAILED/INVALID and complete empty searches).
        if (attempts.isEmpty() && candidates.isEmpty() && recovered.isEmpty() && !original.equals(query)) return null;
        if (!Objects.equals(QuerySemantics.verification(query), QuerySemantics.verification(original))
                && !supportingVerificationAvailable(input.supportingFacts())) throw new VerificationUnavailable();
        boolean complete = input.complete();
        FactState state = input.state();
        List<StableCode> diagnostics = input.diagnostics();
        if (excluded) {
            complete = !attempts.isEmpty() && attempts.stream().allMatch(FactTargetProjection::completedAttempt);
            boolean failed = attempts.stream().anyMatch(attempt -> attempt.state() == FactAttempt.State.FAILED);
            // Diagnostics have no provider attribution. Excluding a different provider cannot
            // establish that retained diagnostics ceased to apply.
            if (!diagnostics.isEmpty()) complete = false;
            state = !diagnostics.isEmpty() ? input.state() : failed ? FactState.FAILED : candidates.size() > 1 ? FactState.CONFLICT
                    : candidates.size() == 1 ? FactState.VALUE : !recovered.isEmpty() ? FactState.PARTIAL
                    : FactState.NO_CANDIDATE;
        }
        return new FactResult(state, complete, candidates, attempts, diagnostics,
                input.supportingFacts(), recovered);
    }
    private static boolean supportingVerificationAvailable(List<SupportingFact<?>> roots) {
        ArrayDeque<SupportingFact<?>> pending = new ArrayDeque<>(roots);
        Set<FactResult<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!pending.isEmpty()) {
            SupportingFact<?> support = pending.removeFirst();
            FactResult<?> result = support.result();
            if (!seen.add(result)) continue;
            if (result.candidates().isEmpty() && result.recoveredCandidates().isEmpty()
                    && result.attempts().stream().noneMatch(FactTargetProjection::completedAttempt)) return false;
            for (ValueCandidate<?> candidate : result.candidates())
                if (candidate.evidence().isEmpty() || candidate.evidence().stream()
                        .anyMatch(evidence -> !evidence.method().supports(support.query()))) return false;
            pending.addAll(result.supportingFacts());
        }
        return true;
    }
    private static ProviderKind provider(FactAttempt attempt) {
        if (attempt instanceof FactAttempt.FromSource source) return source.source().providerAttempt().kind();
        if (attempt instanceof FactAttempt.FromProvider provider) return provider.provider().kind();
        return null;
    }
    private static boolean completedAttempt(FactAttempt attempt) {
        if (attempt.state() != FactAttempt.State.CANDIDATE && attempt.state() != FactAttempt.State.MISS) return false;
        if (attempt instanceof FactAttempt.FromSource from)
            return from.source().state() == SourceState.READY
                    && from.source().providerAttempt().terminal() == ProviderTerminalState.COMPLETED
                    && from.codeRule().map(CodeRuleObservation::complete).orElse(true);
        return attempt instanceof FactAttempt.FromProvider from && from.provider().terminal() == ProviderTerminalState.COMPLETED;
    }
    public static void checkMergeInterrupted() {
        if (Thread.currentThread().isInterrupted())
            throw new java.util.concurrent.CancellationException("typed report merge cancelled");
    }
}
