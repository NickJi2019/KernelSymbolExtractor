package io.github.nickji2019.kernelsymbolextractor.internal.input.image

import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import java.nio.ByteBuffer

/** Identifies the kernel image format from its header. */
internal fun kernelFormat(bytes: ByteBuffer): DetectedFormat =
    when {
        bytes.remaining() >= 2 &&
            (bytes.get(0).toInt() and 0xff) == 0x1f &&
            (bytes.get(1).toInt() and 0xff) == 0x8b -> DetectedFormat.GZIP

        bytes.remaining() >= 4 &&
            (bytes.get(0).toInt() and 0xff) == 0x02 &&
            (bytes.get(1).toInt() and 0xff) == 0x21 &&
            (bytes.get(2).toInt() and 0xff) == 0x4c &&
            (bytes.get(3).toInt() and 0xff) == 0x18 -> DetectedFormat.LZ4_LEGACY

        bytes.remaining() >= 60 && ascii(bytes, 56, 4) == "ARMd" -> DetectedFormat.ARM64_IMAGE

        else -> DetectedFormat.UNKNOWN
    }

/** Checks whether an image header is structurally supported. */
internal fun imageCheck(header: ByteBuffer): SourceState? {
    if (header.remaining() < 64 || ascii(header, 56, 4) != "ARMd")
        return SourceState.SOURCE_CORRUPT
    val imageSize = littleLong(header, 16)
    if (imageSize in 1..63) return SourceState.SOURCE_CORRUPT
    val flags = littleLong(header, 24)
    if (flags ushr 4 != 0L || (32..48 step 8).any { littleLong(header, it) != 0L })
        return SourceState.FORMAT_UNSUPPORTED
    return null
}

/** Reads a little-endian 32-bit integer from a byte buffer. */
internal fun littleInt(bytes: ByteBuffer, offset: Int): Int =
    (bytes.get(offset).toInt() and 0xff) or
        ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
        ((bytes.get(offset + 2).toInt() and 0xff) shl 16) or
        ((bytes.get(offset + 3).toInt() and 0xff) shl 24)

/** Reads a little-endian 64-bit integer from a byte buffer. */
internal fun littleLong(bytes: ByteBuffer, offset: Int): Long {
    var value = 0L
    for (index in 0..7) value =
        value or ((bytes.get(offset + index).toLong() and 0xffL) shl (index * 8))
    return value
}

/** Decodes a fixed byte range as ASCII text. */
internal fun ascii(bytes: ByteBuffer, offset: Int, count: Int): String =
    String(ByteArray(count) { bytes.get(offset + it) }, Charsets.US_ASCII)
