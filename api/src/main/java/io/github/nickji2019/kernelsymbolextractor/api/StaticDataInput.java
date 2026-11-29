package io.github.nickji2019.kernelsymbolextractor.api;

/** Caller-declared Image source and _text byte position in the decoded Image. */
public sealed interface StaticDataInput permits StaticDataInput.AndroidBootWithFacts,
        StaticDataInput.AndroidBootForAnalysis {
    ArtifactSource source();
    UInt64 textImageOffset();

    record AndroidBootWithFacts(ArtifactSource source, UInt64 textImageOffset,
            FactReport dependencies) implements StaticDataInput {
        public AndroidBootWithFacts {
            ModelSupport.require(source, "source");
            ModelSupport.require(textImageOffset, "textImageOffset");
            ModelSupport.require(dependencies, "dependencies");
        }
    }

    record AndroidBootForAnalysis(ArtifactSource source, UInt64 textImageOffset)
            implements StaticDataInput {
        public AndroidBootForAnalysis {
            ModelSupport.require(source, "source");
            ModelSupport.require(textImageOffset, "textImageOffset");
        }
    }
}
