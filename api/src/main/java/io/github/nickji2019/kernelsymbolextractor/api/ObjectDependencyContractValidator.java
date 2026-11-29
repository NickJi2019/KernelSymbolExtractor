package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.ArrayList;
import java.util.List;

/** Checks that Image object supports reproduce the final companion observations. */
final class ObjectDependencyContractValidator {
    private ObjectDependencyContractValidator() {}

    static void validate(AnalysisRequest request, RecognitionReport report) {
        for (ProviderAttempt attempt : report.attempts()) {
            if (!(attempt instanceof ProviderAttempt.Completed completed)
                    || completed.kind() != ProviderKind.STATIC_DATA) continue;
            for (SourceReport source : completed.report().sources())
                for (ProviderObservation observation : source.observations()) {
                    if (!(observation instanceof ProviderObservation.Candidate candidate)) continue;
                    if (!(candidate.probe() instanceof ProbeSpec.InitializedObject)) invalid();
                    ProbeSpec.InitializedObject probe = (ProbeSpec.InitializedObject) candidate.probe();
                    FactQuery.InitializedObject object = request.queries().stream()
                            .filter(q -> q.key().equals(candidate.factKey()))
                            .filter(FactQuery.InitializedObject.class::isInstance)
                            .map(FactQuery.InitializedObject.class::cast).findFirst().orElse(null);
                    if (object == null || !object.symbolName().equals(probe.symbolName())
                            || !object.typeName().equals(probe.typeName())) invalid();
                    FactQuery.StructLayout layout = single(request.queries(), FactQuery.StructLayout.class,
                            object.key() + ".layout", object.typeName(), object.verification());
                    FactQuery.SymbolLookup symbol = singleSymbol(request.queries(), object);
                    List<SupportObservation> expected = new ArrayList<>();
                    addExpected(report, layout, expected);
                    addExpected(report, symbol, expected);
                    if (!expected.equals(candidate.supports())) invalid();
                }
        }
    }

    private static <T extends FactValue> void addExpected(RecognitionReport report,
            FactQuery<T> query, List<SupportObservation> output) {
        if (!(report.fact(query.key()) instanceof CandidateResult<?>)) invalid();
        CandidateResult<?> result = (CandidateResult<?>) report.fact(query.key());
        if (!result.usable()
                || result.candidates().size() != 1) invalid();
        ValueCandidate<?> candidate = result.candidates().get(0);
        DependencyLink link = new DependencyLink(query, candidate);
        for (CandidateEvidence evidence : candidate.evidence()) {
            checkOriginal(report.attempts(), query, candidate.value(), evidence);
            output.add(new SupportObservation(evidence.probe(), candidate.value(),
                    evidence.location(), ProviderProbeCatalog.family(evidence.providerKind()),
                    evidence.supports(), java.util.Optional.of(link)));
        }
    }

    private static void checkOriginal(List<ProviderAttempt> attempts, FactQuery<?> query,
            FactValue value, CandidateEvidence evidence) {
        if (evidence.callOrdinal() >= attempts.size()
                || !(attempts.get(evidence.callOrdinal()) instanceof ProviderAttempt.Completed)) invalid();
        ProviderAttempt.Completed completed = (ProviderAttempt.Completed) attempts.get(evidence.callOrdinal());
        if (
                completed.callOrdinal() != evidence.callOrdinal()
                || completed.kind() != evidence.providerKind()
                || evidence.sourceOrdinal() >= completed.report().sources().size()) invalid();
        SourceReport source = completed.report().sources().get(evidence.sourceOrdinal());
        if (source.sourceKind() != evidence.sourceKind()
                || source.detectedFormat() != evidence.detectedFormat()
                || evidence.observationOrdinal() >= source.observations().size()) invalid();
        ProviderObservation raw = source.observations().get(evidence.observationOrdinal());
        if (!(raw instanceof ProviderObservation.Candidate candidate)
                || !candidate.factKey().equals(query.key()) || !candidate.probe().equals(evidence.probe())
                || !candidate.value().equals(value) || !candidate.location().equals(evidence.location())
                || !candidate.supports().equals(evidence.supports())) invalid();
    }

    private static <T extends FactQuery<?>> T single(List<FactQuery<?>> queries, Class<T> type,
            String key, String typeName, VerificationPolicy policy) {
        List<T> found = queries.stream().filter(type::isInstance).map(type::cast)
                .filter(q -> q.key().equals(key)
                        && ((FactQuery.StructLayout) q).typeName().equals(typeName)
                        && ((FactQuery.StructLayout) q).verification().equals(policy)).toList();
        if (found.size() != 1) invalid();
        return found.get(0);
    }

    private static FactQuery.SymbolLookup singleSymbol(List<FactQuery<?>> queries,
            FactQuery.InitializedObject object) {
        List<FactQuery.SymbolLookup> found = queries.stream()
                .filter(FactQuery.SymbolLookup.class::isInstance)
                .map(FactQuery.SymbolLookup.class::cast)
                .filter(q -> q.key().equals(object.key() + ".symbol")
                        && q.symbolName().equals(object.symbolName())
                        && q.addressSpace() == AddressSpace.TEXT_RELATIVE
                        && q.filter().equals(SymbolFilter.any())
                        && q.verification().equals(object.verification())).toList();
        if (found.size() != 1) invalid();
        return found.get(0);
    }

    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                "dependencies");
    }
}
