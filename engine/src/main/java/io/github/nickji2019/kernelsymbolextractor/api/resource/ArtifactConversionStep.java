package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Objects;

/** One completed, bounded slice or decompression step between recognized payloads. */
public final class ArtifactConversionStep {
    private final ArtifactConversionOperation operation;
    private final UInt64 inputOffset;
    private final UInt64 inputLength;
    private final DetectedFormat outputFormat;
    private final UInt64 outputByteCount;

    public ArtifactConversionStep(ArtifactConversionOperation operation, UInt64 inputOffset,
            UInt64 inputLength, DetectedFormat outputFormat, UInt64 outputByteCount) {
        this.operation = ModelSupport.require(operation, "operation");
        this.inputOffset = ModelSupport.require(inputOffset, "inputOffset");
        this.inputLength = ModelSupport.require(inputLength, "inputLength");
        this.outputFormat = ModelSupport.require(outputFormat, "outputFormat");
        this.outputByteCount = ModelSupport.require(outputByteCount, "outputByteCount");
    }
    public ArtifactConversionOperation operation() { return operation; }
    public UInt64 inputOffset() { return inputOffset; }
    public UInt64 inputLength() { return inputLength; }
    public DetectedFormat outputFormat() { return outputFormat; }
    public UInt64 outputByteCount() { return outputByteCount; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof ArtifactConversionStep that
                && operation == that.operation && inputOffset.equals(that.inputOffset)
                && inputLength.equals(that.inputLength) && outputFormat == that.outputFormat
                && outputByteCount.equals(that.outputByteCount);
    }
    @Override public int hashCode() {
        return Objects.hash(operation, inputOffset, inputLength, outputFormat, outputByteCount);
    }
}
