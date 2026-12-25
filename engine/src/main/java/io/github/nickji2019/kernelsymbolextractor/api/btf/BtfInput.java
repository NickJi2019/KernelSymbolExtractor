package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import java.util.List;

/**
 * Describes the inputs used by the earlier BTF provider API.
 * The current built-in provider accepts a prepared {@link BtfTable} or
 * {@link Arm64Image}. Neither variant of this interface is a {@link KernelResource}.
 */
public sealed interface BtfInput permits BtfInput.Raw, BtfInput.Materials {
    /** Describes a standalone BTF source and its target. */
    record Raw(ArtifactSource source, BtfTarget target) implements BtfInput {
        public Raw {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /** Holds the materials returned by explicit BTF conversions. */
    record Materials(List<BtfMaterial> values) implements BtfInput {
        public Materials {
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "values");
        }
    }
}
