package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

/**
 * Evidence for a candidate retained from a damaged source.
 */
public record RecoveryEvidence(EvidenceMethod method, SourceAttempt source,
                               EvidenceLocation location, RecoveryStatus status) implements FactEvidence {
    public RecoveryEvidence {
        ModelSupport.require(method, "method");
        ModelSupport.require(source, "source");
        ModelSupport.require(location, "location");
        ModelSupport.require(status, "status");
        if (source.state() != SourceState.PARTIAL && source.state() != SourceState.BTF_CORRUPT)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "source");
    }
}
