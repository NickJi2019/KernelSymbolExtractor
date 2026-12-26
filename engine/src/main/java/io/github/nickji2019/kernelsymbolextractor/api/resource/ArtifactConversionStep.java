/*
 * Describes one conversion from an input range to an output artifact format and size.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One completed, bounded slice or decompression step between recognized payloads.
 *
 * @param operation artifact conversion operation
 * @param inputOffset starting byte offset in the input artifact
 * @param inputLength byte length of the input region
 * @param outputFormat format produced by the conversion
 * @param outputByteCount byte count of the converted artifact
 */
public record ArtifactConversionStep(
        ArtifactConversionOperation operation,
        UInt64 inputOffset,
        UInt64 inputLength,
        DetectedFormat outputFormat,
        UInt64 outputByteCount) {
    /**
     * Validates and stores the input range, output format and output byte count for a conversion.
     *
     * @param operation artifact conversion operation
     * @param inputOffset starting byte offset in the input artifact
     * @param inputLength byte length of the input region
     * @param outputFormat format produced by the conversion
     * @param outputByteCount byte count of the converted artifact
     */
    public ArtifactConversionStep(
            ArtifactConversionOperation operation,
            UInt64 inputOffset,
            UInt64 inputLength,
            DetectedFormat outputFormat,
            UInt64 outputByteCount) {
        this.operation = ModelSupport.require(operation, "operation");
        this.inputOffset = ModelSupport.require(inputOffset, "inputOffset");
        this.inputLength = ModelSupport.require(inputLength, "inputLength");
        this.outputFormat = ModelSupport.require(outputFormat, "outputFormat");
        this.outputByteCount = ModelSupport.require(outputByteCount, "outputByteCount");
    }

    /**
     * Compares conversion steps by their operation and coordinate metadata.
     *
     * @param other object to compare with this conversion step
     * @return whether the supplied object is equal to this conversion step
     */
    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ArtifactConversionStep that
                        && operation == that.operation
                        && inputOffset.equals(that.inputOffset)
                        && inputLength.equals(that.inputLength)
                        && outputFormat == that.outputFormat
                        && outputByteCount.equals(that.outputByteCount);
    }
}
