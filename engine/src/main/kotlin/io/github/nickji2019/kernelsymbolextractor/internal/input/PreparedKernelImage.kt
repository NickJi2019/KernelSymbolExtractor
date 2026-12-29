package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState

/** Signals failure while allocating or using a scratch resource during artifact resolution. */
class ScratchResourceFailed : RuntimeException()

/**
 * Represents either a rejected kernel image or a validated image ready for further artifact
 * discovery.
 */
internal sealed interface PreparedKernelImage {
    /**
     * Describes a prepared-image failure with its source state, reason, format, and conversion
     * history.
     */
    data class Invalid(
        val state: SourceState,
        val reason: String,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedKernelImage

    /**
     * Carries validated image bytes, their logical size, endianness, detected format, and
     * conversion history.
     */
    data class Ready(
        val bytes: ByteArray,
        val size: Int,
        val declaredSize: Long,
        val endianness: Endianness,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedKernelImage
}
