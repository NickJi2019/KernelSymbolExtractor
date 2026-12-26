package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Objects;

/**
 * Informational build provenance without a report or manifest digest.
 */
public record ExtractorBuildIdentity(DistributionKind distributionKind, String rootCoordinate, String version,
                                     String sourceCommit, SourceTreeState sourceTreeState) {
    public ExtractorBuildIdentity(DistributionKind distributionKind, String rootCoordinate,
                                  String version, String sourceCommit, SourceTreeState sourceTreeState) {
        this.distributionKind = ModelSupport.require(distributionKind, "distributionKind");
        this.rootCoordinate = ModelSupport.requireString(rootCoordinate, "rootCoordinate");
        this.version = ModelSupport.requireString(version, "version");
        this.sourceCommit = sourceCommit;
        this.sourceTreeState = ModelSupport.require(sourceTreeState, "sourceTreeState");
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof ExtractorBuildIdentity that
                && distributionKind == that.distributionKind
                && rootCoordinate.equals(that.rootCoordinate)
                && version.equals(that.version)
                && Objects.equals(sourceCommit, that.sourceCommit)
                && sourceTreeState == that.sourceTreeState;
    }
}
