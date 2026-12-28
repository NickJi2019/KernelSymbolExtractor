/*
 * Describes static-data extraction input, including facts that can qualify interpretation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Source identity, dependency facts and _text position for static-data extraction. */
public sealed interface StaticDataInput permits StaticDataInput.AndroidBootWithFacts {
    /**
     * Returns the artifact source used for static-data extraction.
     *
     * @return source artifact
     */
    KernelSource source();

    /**
     * Returns the text-image offset declared for the Android boot input.
     *
     * @return byte offset of the text base within the decoded image
     */
    UInt64 textImageOffset();

    /**
     * Combines an Android boot source and text offset with dependency facts.
     *
     * @param source source of stable bytes for this input
     * @param textImageOffset byte offset of the text base within the decoded image
     * @param dependencies fact report containing prerequisite facts
     */
    record AndroidBootWithFacts(
            KernelSource source, UInt64 textImageOffset, FactReport dependencies)
            implements StaticDataInput {
        /** Validates and stores the source, offset and dependency report. */
        public AndroidBootWithFacts {
            ModelSupport.require(source, "source");
            ModelSupport.require(textImageOffset, "textImageOffset");
            ModelSupport.require(dependencies, "dependencies");
        }
    }
}
