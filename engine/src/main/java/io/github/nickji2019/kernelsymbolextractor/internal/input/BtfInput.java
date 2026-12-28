/*
 * Selects raw BTF input or already converted BTF materials for extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;

import java.util.List;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;

/**
 * Describes the inputs used by the earlier BTF provider API. The current built-in provider accepts
 * a prepared {@link BtfTable} or {@link Arm64Image}. Neither variant of this interface is a {@link
 * KernelResource}.
 */
public sealed interface BtfInput permits BtfInput.Raw, BtfInput.Materials {
    /**
     * Describes a standalone BTF source and its target.
     *
     * @param source source input
     * @param target rule target
     */
    record Raw(KernelSource source, BtfTarget target) implements BtfInput {
        /** Provides BTF from a raw input source that must be converted during processing. */
        public Raw {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /**
     * Holds the materials returned by explicit BTF conversions.
     *
     * @param values material values
     */
    record Materials(List<BtfMaterial> values) implements BtfInput {
        /** Provides one or more prebuilt BTF materials for direct analysis. */
        public Materials {
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "values");
        }
    }
}
