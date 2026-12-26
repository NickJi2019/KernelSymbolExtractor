/*
 * Carries the evidence supporting recovery of a fact.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

/**
 * Evidence for a candidate retained from a damaged source.
 *
 * @param method evidence acquisition method
 * @param source source attempt associated with the recovery evidence
 * @param location location of the evidence in its source
 * @param status recovery status of the evidence
 */
public record RecoveryEvidence(
        EvidenceMethod method,
        SourceAttempt source,
        EvidenceLocation location,
        RecoveryStatus status)
        implements FactEvidence {
    /** Validates and stores recovery evidence metadata. */
    public RecoveryEvidence {
        ModelSupport.require(method, "method");
        ModelSupport.require(source, "source");
        ModelSupport.require(location, "location");
        ModelSupport.require(status, "status");
        if (source.state() != SourceState.PARTIAL && source.state() != SourceState.BTF_CORRUPT)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "source");
    }
}
