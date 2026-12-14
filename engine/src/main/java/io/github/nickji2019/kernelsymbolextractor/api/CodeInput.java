package io.github.nickji2019.kernelsymbolextractor.api;

/** Caller-declared source and mapping for one blocking code query. */
public sealed interface CodeInput permits CodeInput.Arm64Image, CodeInput.AndroidBoot {
    record Arm64Image(ArtifactSource source, UInt64 textImageOffset) implements CodeInput {
        public Arm64Image {
            ModelSupport.require(source, "source");
            ModelSupport.require(textImageOffset, "textImageOffset");
            if ((textImageOffset.toBits() & 3L) != 0)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "textImageOffset");
        }
    }

    /** A boot v3/v4 source whose kernel payload is an uncompressed ARM64 Image. */
    record AndroidBoot(ArtifactSource source, UInt64 textImageOffset) implements CodeInput {
        public AndroidBoot {
            ModelSupport.require(source, "source");
            ModelSupport.require(textImageOffset, "textImageOffset");
            if ((textImageOffset.toBits() & 3L) != 0)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "textImageOffset");
        }
    }
}
