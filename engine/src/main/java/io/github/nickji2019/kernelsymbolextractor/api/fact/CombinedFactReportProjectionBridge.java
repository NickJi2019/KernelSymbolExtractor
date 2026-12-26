package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Internal engine construction seam. This type is unsupported for application callers.
 *
 * @hidden
 */
public final class CombinedFactReportProjectionBridge {
    private CombinedFactReportProjectionBridge() {
    }

    /**
     * Builds a final caller-only report after the engine has closed its validated fact graph.
     */
    public static CombinedFactReport project(AnalysisRequest callerRequest,
                                             ExtractorBuildIdentity producer,
                                             Map<FactQuery<?>, FactResult<? extends FactValue>> callerResults,
                                             List<ProviderAttempt> attempts, List<SourceAttempt> sources) {
        ModelSupport.require(callerRequest, "callerRequest");
        ModelSupport.require(producer, "producer");
        ModelSupport.require(callerResults, "callerResults");
        ModelSupport.require(attempts, "attempts");
        ModelSupport.require(sources, "sources");
        if (callerResults.size() != callerRequest.queries().size()) invalid("facts");
        Iterator<FactQuery<?>> supplied = callerResults.keySet().iterator();
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> ordered = new LinkedHashMap<>();
        for (FactQuery<?> query : callerRequest.queries()) {
            if (!supplied.hasNext() || !query.equals(supplied.next())) invalid("facts");
            FactResult<? extends FactValue> result = callerResults.get(query);
            if (result == null) invalid("facts");
            ordered.put(query, result);
        }
        if (supplied.hasNext()) invalid("facts");
        return new CombinedFactReport(callerRequest, producer, ordered,
                List.copyOf(attempts), List.copyOf(sources));
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
