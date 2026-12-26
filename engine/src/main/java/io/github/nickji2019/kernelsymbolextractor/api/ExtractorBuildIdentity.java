/*
 * Describes the distribution coordinate, version, source revision, and source-tree state of a
 * producer build.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Objects;

/**
 * Informational build provenance without a report or manifest digest.
 *
 * @param distributionKind distribution kind
 * @param rootCoordinate root coordinate
 * @param version version text
 * @param sourceCommit source commit
 * @param sourceTreeState source tree state
 */
public record ExtractorBuildIdentity(
        DistributionKind distributionKind,
        String rootCoordinate,
        String version,
        String sourceCommit,
        SourceTreeState sourceTreeState) {
    /**
     * Requires valid nonblank build coordinates, version, commit, and source-tree state.
     *
     * @param distributionKind distribution kind
     * @param rootCoordinate root coordinate
     * @param version version text
     * @param sourceCommit source commit
     * @param sourceTreeState source tree state
     */
    public ExtractorBuildIdentity(
            DistributionKind distributionKind,
            String rootCoordinate,
            String version,
            String sourceCommit,
            SourceTreeState sourceTreeState) {
        this.distributionKind = ModelSupport.require(distributionKind, "distributionKind");
        this.rootCoordinate = ModelSupport.requireString(rootCoordinate, "rootCoordinate");
        this.version = ModelSupport.requireString(version, "version");
        this.sourceCommit = sourceCommit;
        this.sourceTreeState = ModelSupport.require(sourceTreeState, "sourceTreeState");
    }

    /**
     * Compares build identities by all declared identity fields.
     *
     * @param other object to compare with this value
     * @return whether the objects are equal
     */
    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ExtractorBuildIdentity that
                        && distributionKind == that.distributionKind
                        && rootCoordinate.equals(that.rootCoordinate)
                        && version.equals(that.version)
                        && Objects.equals(sourceCommit, that.sourceCommit)
                        && sourceTreeState == that.sourceTreeState;
    }
}
