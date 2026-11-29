package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure candidate projection shared by provider reports and the recognizer. */
final class CandidateProjection {
    private CandidateProjection() {}
    private static final StableCode NONE = new StableCode("none");
    private static final Comparator<CandidateEvidence> EVIDENCE_ORDER = Comparator
            .comparingInt(CandidateEvidence::callOrdinal)
            .thenComparingInt(CandidateEvidence::sourceOrdinal)
            .thenComparingInt(CandidateEvidence::observationOrdinal);
    private record FactProbe(String factKey, ProbeSpec probe) {}
    private record ObservationRef(int ordinal, ProviderObservation observation) {}
    private record SourceRef(int callOrdinal, int sourceOrdinal) {}
    private record Recipe(EvidenceFamily family, ProbeSpec probe) {}

    static Map<String, CandidateResult<FactValue>> project(ExtractionRequestSet request,
            List<ProviderAttempt> attempts) {
        Map<SourceRef, Map<FactProbe, List<ObservationRef>>> index = new HashMap<>();
        for (ProviderAttempt attempt : attempts) {
            if (!(attempt instanceof ProviderAttempt.Completed completed)) continue;
            List<SourceReport> sources = completed.report().sources();
            for (int sourceOrdinal = 0; sourceOrdinal < sources.size(); sourceOrdinal++) {
                Map<FactProbe, List<ObservationRef>> byProbe = new HashMap<>();
                List<ProviderObservation> observations = sources.get(sourceOrdinal).observations();
                for (int ordinal = 0; ordinal < observations.size(); ordinal++) {
                    ProviderObservation observation = observations.get(ordinal);
                    byProbe.computeIfAbsent(new FactProbe(observation.factKey(), observation.probe()),
                            ignored -> new ArrayList<>()).add(new ObservationRef(ordinal, observation));
                }
                index.put(new SourceRef(attempt.callOrdinal(), sourceOrdinal), byProbe);
            }
        }
        LinkedHashMap<String, CandidateResult<FactValue>> facts = new LinkedHashMap<>();
        for (FactRequirement requirement : request.facts())
            facts.put(requirement.key(), resolve(requirement, attempts, index));
        return java.util.Collections.unmodifiableMap(facts);
    }

    private static CandidateResult<FactValue> resolve(FactRequirement fact,
            List<ProviderAttempt> runs,
            Map<SourceRef, Map<FactProbe, List<ObservationRef>>> index) {
        for (ProbeSpec probe : fact.probes()) if (probe instanceof ProbeSpec.DerivedExpression)
            return new CandidateResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(),
                    List.of(new StableCode("candidate.derived_projection_unavailable")));
        Map<FactValue, List<CandidateEvidence>> grouped = new LinkedHashMap<>();
        List<FactAttempt> factAttempts = new ArrayList<>();
        Set<StableCode> diagnostics = new LinkedHashSet<>();
        boolean complete = true;
        boolean applicable = false;
        boolean failed = false;
        for (int probeOrdinal = 0; probeOrdinal < fact.probes().size(); probeOrdinal++) {
            ProbeSpec probe = fact.probes().get(probeOrdinal);
            boolean hasCall = false;
            for (ProviderAttempt run : runs) {
                if (!ProviderProbeCatalog.accepts(run.kind(), probe)) continue;
                hasCall = true;
                applicable = true;
                if (run instanceof ProviderAttempt.Stopped stopped) {
                    complete = false;
                    if (stopped.state() != ProviderAttempt.State.SKIPPED) failed = true;
                    factAttempts.add(new FactAttempt(run.callOrdinal(), -1, probeOrdinal,
                            stopped.state() == ProviderAttempt.State.SKIPPED
                                    ? FactAttempt.State.SKIPPED : FactAttempt.State.FAILED,
                            stopped.reason()));
                    continue;
                }
                ProviderReport report = ((ProviderAttempt.Completed) run).report();
                if (report.terminal() != ProviderTerminalState.COMPLETED) complete = false;
                for (int sourceOrdinal = 0; sourceOrdinal < report.sources().size(); sourceOrdinal++) {
                    SourceReport source = report.sources().get(sourceOrdinal);
                    List<ObservationRef> observations = index.get(new SourceRef(run.callOrdinal(), sourceOrdinal))
                            .getOrDefault(new FactProbe(fact.key(), probe), List.of());
                    if (observations.isEmpty()) {
                        complete = false;
                        failed = true;
                        factAttempts.add(new FactAttempt(run.callOrdinal(), sourceOrdinal, probeOrdinal,
                                FactAttempt.State.FAILED, new StableCode("provider.missing_observation")));
                        continue;
                    }
                    FactAttempt.State state = FactAttempt.State.CANDIDATE;
                    StableCode reason = NONE;
                    for (ObservationRef ref : observations) {
                        ProviderObservation observation = ref.observation();
                        if (observation instanceof ProviderObservation.Candidate candidate) {
                            if (!FactValueRules.matchesType(candidate.value(), fact.valueType()))
                                diagnostics.add(new StableCode("fact.type_mismatch"));
                            else if (!FactValueRules.satisfies(candidate.value(), fact.constraints()))
                                diagnostics.add(new StableCode("fact.constraint_failed"));
                            else grouped.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>()).add(
                                    new CandidateEvidence(run.callOrdinal(), sourceOrdinal, ref.ordinal(),
                                            report.kind(), source.sourceKind(), source.detectedFormat(), probe,
                                            candidate.location(), candidate.supports()));
                        } else if (observation instanceof ProviderObservation.Miss miss) {
                            state = FactAttempt.State.MISS; reason = miss.reason();
                        } else if (observation instanceof ProviderObservation.Unavailable unavailable) {
                            state = FactAttempt.State.UNAVAILABLE; reason = unavailable.reason();
                            complete = false;
                        } else if (observation instanceof ProviderObservation.Failed failure) {
                            state = FactAttempt.State.FAILED; reason = failure.reason();
                            complete = false; failed = true;
                        }
                    }
                    factAttempts.add(new FactAttempt(run.callOrdinal(), sourceOrdinal, probeOrdinal, state, reason));
                }
            }
            if (!hasCall) {
                complete = false;
                factAttempts.add(new FactAttempt(-1, -1, probeOrdinal,
                        FactAttempt.State.NO_INPUT, new StableCode("recognition.input_missing")));
            }
        }
        List<ValueCandidate<FactValue>> candidates = new ArrayList<>();
        for (Map.Entry<FactValue, List<CandidateEvidence>> entry : grouped.entrySet()) {
            List<CandidateEvidence> evidence = new ArrayList<>(entry.getValue());
            evidence.sort(EVIDENCE_ORDER);
            Set<EvidenceFamily> families = new HashSet<>();
            Set<Recipe> recipes = new HashSet<>();
            for (CandidateEvidence item : evidence) {
                EvidenceFamily family = ProviderProbeCatalog.family(item.providerKind());
                families.add(family);
                recipes.add(new Recipe(family, item.probe()));
            }
            VerificationLevel confidence = families.size() > 1 ? VerificationLevel.CROSS_METHOD
                    : recipes.size() > 1 ? VerificationLevel.SAME_METHOD
                    : VerificationLevel.SINGLE_SOURCE;
            boolean policySatisfied;
            if (fact.verification() instanceof VerificationPolicy.RequireIndependentFamilies policy)
                policySatisfied = families.size() >= policy.minimum();
            else {
                VerificationPolicy.AllowIndependentRecipes policy =
                        (VerificationPolicy.AllowIndependentRecipes) fact.verification();
                policySatisfied = recipes.stream().filter(recipe -> recipe.family() == policy.family())
                        .count() >= policy.minimum();
            }
            candidates.add(new ValueCandidate<>(entry.getKey(), confidence, policySatisfied, evidence));
        }
        candidates.sort((left, right) -> EVIDENCE_ORDER.compare(
                left.evidence().get(0), right.evidence().get(0)));
        FactState state = !diagnostics.isEmpty() ? FactState.INVALID
                : candidates.size() > 1 ? FactState.CONFLICT
                : candidates.size() == 1 ? FactState.VALUE
                : !applicable ? FactState.UNSUPPORTED
                : failed ? FactState.FAILED : FactState.NO_CANDIDATE;
        return new CandidateResult<>(state, complete, candidates, factAttempts,
                new ArrayList<>(diagnostics));
    }
}
