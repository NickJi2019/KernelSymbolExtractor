package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Objects;

/** Informational build provenance without a report or manifest digest. */
public final class ExtractorBuildIdentity {
    private final DistributionKind distributionKind;
    private final String rootCoordinate;
    private final String version;
    private final String sourceCommit;
    private final SourceTreeState sourceTreeState;

    public ExtractorBuildIdentity(DistributionKind distributionKind, String rootCoordinate,
            String version, String sourceCommit, SourceTreeState sourceTreeState) {
        this.distributionKind = ModelSupport.require(distributionKind, "distributionKind");
        this.rootCoordinate = ModelSupport.requireString(rootCoordinate, "rootCoordinate");
        this.version = ModelSupport.requireString(version, "version");
        this.sourceCommit = sourceCommit;
        this.sourceTreeState = ModelSupport.require(sourceTreeState, "sourceTreeState");
    }

    public DistributionKind distributionKind() { return distributionKind; }
    public String rootCoordinate() { return rootCoordinate; }
    public String version() { return version; }
    public String sourceCommit() { return sourceCommit; }
    public SourceTreeState sourceTreeState() { return sourceTreeState; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof ExtractorBuildIdentity that
                && distributionKind == that.distributionKind
                && rootCoordinate.equals(that.rootCoordinate)
                && version.equals(that.version)
                && Objects.equals(sourceCommit, that.sourceCommit)
                && sourceTreeState == that.sourceTreeState;
    }
    @Override public int hashCode() {
        return Objects.hash(distributionKind, rootCoordinate, version, sourceCommit, sourceTreeState);
    }
}
