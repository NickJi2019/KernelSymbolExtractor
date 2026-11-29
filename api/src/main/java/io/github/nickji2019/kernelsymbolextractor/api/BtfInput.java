package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Caller-selected BTF input for one blocking provider call. */
public sealed interface BtfInput permits BtfInput.Raw, BtfInput.Materials {
    /** A standalone BTF table. The provider owns one read lease for the call. */
    record Raw(ArtifactSource source, BtfTarget target) implements BtfInput {
        public Raw {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /** BTF materials prepared by explicit source conversion. */
    record Materials(List<BtfMaterial> values) implements BtfInput {
        public Materials {
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "values");
        }
    }
}
