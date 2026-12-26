package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Caller-declared Image source and _text byte position in the decoded Image.
 */
public sealed interface StaticDataInput permits StaticDataInput.AndroidBootWithFacts {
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
}
