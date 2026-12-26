/*
 * Identifies the origin of a prepared artifact resource.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Provenance for one resource view, retaining the caller's root source object.
 *
 * @param root original artifact supplied for preparation
 * @param sourceKind kind of source artifact
 * @param format detected artifact format
 * @param sourceOffset starting byte offset in the root source
 * @param sourceLength byte length in the root source
 * @param steps conversion steps from the root source to this source
 * @param mappings coordinate mappings applied to the source
 */
public record ResourceOrigin(
        ArtifactSource root,
        SourceKind sourceKind,
        DetectedFormat format,
        UInt64 sourceOffset,
        UInt64 sourceLength,
        List<ArtifactConversionStep> steps,
        List<CoordinateMapping> mappings) {
    /** Validates and stores the source kind and range describing a resource's origin. */
    public ResourceOrigin {
        ModelSupport.require(root, "root");
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(format, "format");
        ModelSupport.require(sourceOffset, "sourceOffset");
        ModelSupport.require(sourceLength, "sourceLength");
        steps = List.copyOf(ModelSupport.require(steps, "steps"));
        mappings = List.copyOf(ModelSupport.require(mappings, "mappings"));
    }
}
