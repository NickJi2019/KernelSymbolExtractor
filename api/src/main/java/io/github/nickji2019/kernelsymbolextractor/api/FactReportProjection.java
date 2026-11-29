package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Type checks the one candidate projection before exposing generic results. */
final class FactReportProjection {
    private final AnalysisRequest request;
    private final Map<String, FactResult<? extends FactValue>> facts;

    FactReportProjection(AnalysisRequest request, RecognitionReport source) {
        this.request = ModelSupport.require(request, "request");
        ModelSupport.require(source, "source");
        if (!source.request().equals(AnalysisRequestAdapter.toLegacy(request))) invalid("request");
        LinkedHashMap<String, FactResult<? extends FactValue>> ordered = new LinkedHashMap<>();
        for (FactQuery<?> query : request.queries()) {
            FactLookup<FactValue> lookup = source.fact(query.key());
            if (!(lookup instanceof CandidateResult<FactValue>)) {
                invalid("facts");
            }
            CandidateResult<FactValue> result = (CandidateResult<FactValue>) lookup;
            ordered.put(query.key(), checked(query, result));
        }
        facts = Map.copyOf(ordered);
    }

    private static <T extends FactValue> FactResult<T> checked(
            FactQuery<T> query, CandidateResult<FactValue> source) {
        List<ValueCandidate<T>> candidates = source.candidates().stream().map(candidate ->
                new ValueCandidate<>(query.valueClass().cast(candidate.value()), candidate.confidence(),
                        candidate.policySatisfied(), candidate.evidence())).toList();
        return new FactResult<>(source.state(), source.complete(), candidates,
                source.attempts(), source.diagnostics());
    }

    <T extends FactValue> FactResult<T> result(FactQuery<T> query) {
        ModelSupport.require(query, "query");
        if (!request.queries().contains(query)) invalid("query");
        @SuppressWarnings("unchecked") FactResult<T> found = (FactResult<T>) facts.get(query.key());
        return found;
    }

    FactResult<? extends FactValue> fact(String key) {
        ModelSupport.requireFactKey(key, "key");
        FactResult<? extends FactValue> found = facts.get(key);
        if (found == null) invalid("key");
        return found;
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
