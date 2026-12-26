package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Provenance for one resource view, retaining the caller's root source object.
 */
public record ResourceOrigin(ArtifactSource root, SourceKind sourceKind, DetectedFormat format,
                             UInt64 sourceOffset, UInt64 sourceLength, List<ArtifactConversionStep> steps,
                             List<CoordinateMapping> mappings) {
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
