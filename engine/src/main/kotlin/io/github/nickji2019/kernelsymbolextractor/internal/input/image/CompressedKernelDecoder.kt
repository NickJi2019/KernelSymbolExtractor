/*
 * Decodes one supported gzip member or legacy LZ4 frame into a bounded ARM64 image candidate.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.image

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer
import java.util.*
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Carries the source state and stable reason for a compressed-image decoding failure. */
internal class CompressedKernelProblem(val state: SourceState, val reason: String) :
    RuntimeException()

/** Holds decoded image storage, its valid byte count, and the compressed input length consumed. */
internal data class DecodedKernelImage(val bytes: ByteArray, val size: Int, val consumed: Long)

/**
 * Holds the decoded byte count and compressed input length consumed when output is streamed
 * elsewhere.
 */
internal data class DecodedKernelInfo(val size: Long, val consumed: Long)

/** Defines the append callback used to receive decoded byte ranges. */
internal fun interface ImageOutput {
    /** Appends the requested range from a decoded output buffer. */
    fun append(bytes: ByteArray, offset: Int, count: Int)
}

/** Reads the decoded Image without reopening or copying the caller's source. */
internal class OwnedImageReader(
    private val image: DecodedKernelImage,
    private val checkpoint: OperationCheckpoint,
) : BoundedReader {
    override val size: Long = image.size.toLong()

    /** Reads a validated range from the owned decoded image as a copied byte chunk. */
    override fun readFully(offset: Long, length: Int): ByteBuffer {
        checkpoint.check()
        if (length !in 1..KernelResource.MAX_READ_BYTES ||
            offset < 0 ||
            offset > size ||
            length.toLong() > size - offset)
            throw InputFailed(StableCode("input.invalid_range"))
        return ByteBuffer.wrap(image.bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
    }
}

/**
 * Single-member gzip and single-frame legacy LZ4; both return one bounded ARM64 Image candidate.
 */
internal object CompressedKernelDecoder {
    const val MAX_IMAGE_BYTES = 134_217_728
    private const val MAX_HEADER_BYTES = 1_048_576
    private const val MAX_PADDING_BYTES = 1_048_576
    private const val MAX_LZ4_BLOCK = 8_388_608
    private const val MAX_LZ4_COMPRESSED_BLOCK = MAX_LZ4_BLOCK + MAX_LZ4_BLOCK / 255 + 16
    private const val LEGACY_LZ4_MAGIC = 0x184c2102L
    private const val MODERN_LZ4_MAGIC = 0x184d2204L

    /** Decodes into an owned in-memory image, subject to the configured maximum image size. */
    fun decode(
        source: SourceReader,
        offset: Long,
        length: Long,
        format: DetectedFormat,
        checkpoint: OperationCheckpoint,
        maxImageBytes: Int = MAX_IMAGE_BYTES
    ): DecodedKernelImage {
        require(maxImageBytes in 0..MAX_IMAGE_BYTES)
        val output = GrowingImage(maxImageBytes)
        val info =
            decodeTo(
                source, offset, length, format, checkpoint, maxImageBytes.toLong(), output::append)
        return output.finish(info.consumed)
    }

    /**
     * Decodes the specified compressed source range to a caller-provided output and reports size
     * and consumed input.
     */
    fun decodeTo(
        source: SourceReader,
        offset: Long,
        length: Long,
        format: DetectedFormat,
        checkpoint: OperationCheckpoint,
        maxImageBytes: Long,
        output: ImageOutput,
        streaming: Boolean = false
    ): DecodedKernelInfo {
        var size = 0L
        val checked = ImageOutput { bytes, at, count ->
            if (count < 0 || size > maxImageBytes - count)
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            output.append(bytes, at, count)
            size += count
        }
        val cursor = Cursor(source, offset, length, checkpoint)
        val consumed =
            when (format) {
                DetectedFormat.GZIP -> decodeGzip(cursor, checkpoint, checked, streaming) { size }
                DetectedFormat.LZ4_LEGACY -> decodeLegacyLz4(cursor, checkpoint, checked, streaming)
                else -> throw IllegalArgumentException("format")
            }
        return DecodedKernelInfo(size, consumed)
    }

    /**
     * Validates and inflates one gzip member, checks its trailer, and verifies permitted trailing
     * padding.
     */
    private fun decodeGzip(
        cursor: Cursor,
        checkpoint: OperationCheckpoint,
        output: ImageOutput,
        streaming: Boolean,
        size: () -> Long
    ): Long {
        val headerCrc = CRC32()
        var headerCount = 0L
        /**
         * Reads one byte through the cursor while updating the gzip header checksum and enforcing
         * the buffered header limit.
         */
        fun headerByte(): Int {
            if (!streaming && headerCount >= MAX_HEADER_BYTES.toLong())
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            val byte = cursor.readByte()
            headerCrc.update(byte)
            headerCount++
            return byte
        }

        val header = IntArray(10) { headerByte() }
        if (header[0] != 0x1f || header[1] != 0x8b)
            problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        if (header[2] != 8) problem(SourceState.FORMAT_UNSUPPORTED, "input.compression_unsupported")
        val flags = header[3]
        if (flags and 0xe0 != 0) problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        if (flags and 0x04 != 0) {
            val extraLength = headerByte() or (headerByte() shl 8)
            repeat(extraLength) { headerByte() }
        }
        if (flags and 0x08 != 0) {
            while (headerByte() != 0) {}
        }
        if (flags and 0x10 != 0) {
            while (headerByte() != 0) {}
        }
        if (flags and 0x02 != 0) {
            if (!streaming && headerCount > MAX_HEADER_BYTES.toLong() - 2)
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            val expected = cursor.readByte() or (cursor.readByte() shl 8)
            if (expected != (headerCrc.value.toInt() and 0xffff))
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        }

        val outputChunk = ByteArray(65_536)
        val dataCrc = CRC32()
        val inflater = Inflater(true)
        try {
            while (!inflater.finished()) {
                checkpoint.check()
                if (inflater.needsInput()) {
                    if (cursor.remaining == 0L)
                        problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
                    val count = cursor.bufferAvailable()
                    inflater.setInput(cursor.buffer(), cursor.bufferOffset(), count)
                    cursor.advance(count)
                }
                val count =
                    try {
                        inflater.inflate(outputChunk)
                    } catch (_: DataFormatException) {
                        problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
                    }
                if (count > 0) {
                    output.append(outputChunk, 0, count)
                    dataCrc.update(outputChunk, 0, count)
                } else if (inflater.needsDictionary() ||
                    (!inflater.finished() && !inflater.needsInput())) {
                    problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
                }
            }
            cursor.rewind(inflater.remaining)
        } finally {
            inflater.end()
        }
        val expectedCrc = cursor.readU32Le()
        val expectedSize = cursor.readU32Le()
        if (expectedCrc != dataCrc.value ||
            expectedSize != (if (streaming) size() and 0xffff_ffffL else size()))
            problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        val consumed = cursor.position
        verifyPadding(cursor, DetectedFormat.GZIP, streaming)
        return consumed
    }

    /**
     * Validates and decodes a legacy LZ4 frame, rejecting unsupported nested frames and invalid
     * trailing blocks.
     */
    private fun decodeLegacyLz4(
        cursor: Cursor,
        checkpoint: OperationCheckpoint,
        output: ImageOutput,
        streaming: Boolean
    ): Long {
        if (cursor.readU32Le() != LEGACY_LZ4_MAGIC)
            problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        var previousWasShort = false
        while (cursor.remaining > 0L) {
            checkpoint.check()
            if (cursor.remaining < 4)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            val blockLength = cursor.readU32Le()
            if (blockLength == 0L) {
                val consumed = cursor.position
                verifyPadding(cursor, DetectedFormat.LZ4_LEGACY, streaming)
                return consumed
            }
            if (blockLength == LEGACY_LZ4_MAGIC || blockLength == MODERN_LZ4_MAGIC)
                problem(SourceState.FORMAT_UNSUPPORTED, "input.compression_unsupported")
            if (previousWasShort) problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            if (blockLength > MAX_LZ4_COMPRESSED_BLOCK)
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            if (blockLength > cursor.remaining)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            val encoded = ByteArray(blockLength.toInt())
            cursor.readInto(encoded)
            val block = decodeLz4Block(encoded, checkpoint)
            output.append(block.bytes, 0, block.size)
            previousWasShort = block.size < MAX_LZ4_BLOCK
        }
        return cursor.position
    }

    /** Pairs one decoded LZ4 block buffer with the number of valid output bytes it contains. */
    private data class Lz4Block(val bytes: ByteArray, val size: Int)

    /**
     * Expands one LZ4 block, checking literal and match bounds and polling the operation
     * checkpoint.
     */
    private fun decodeLz4Block(input: ByteArray, checkpoint: OperationCheckpoint): Lz4Block {
        val output = ByteArray(MAX_LZ4_BLOCK)
        var source = 0
        var destination = 0
        /**
         * Reads an LZ4 length extension and rejects encoded lengths that exceed the remaining block
         * capacity.
         */
        fun expanded(base: Int, extended: Boolean, available: Int): Int {
            if (base > available) problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            var length = base
            if (extended) {
                var part: Int
                do {
                    if (source >= input.size)
                        problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
                    part = input[source++].toInt() and 0xff
                    if (part > available - length)
                        problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
                    length += part
                } while (part == 255)
            }
            return length
        }
        while (source < input.size) {
            checkpoint.check()
            val token = input[source++].toInt() and 0xff
            val literalLength =
                expanded(token ushr 4, token ushr 4 == 15, MAX_LZ4_BLOCK - destination)
            if (literalLength > input.size - source)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            input.copyInto(output, destination, source, source + literalLength)
            source += literalLength
            destination += literalLength
            if (source == input.size) break
            if (input.size - source < 2)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            val offset =
                (input[source].toInt() and 0xff) or ((input[source + 1].toInt() and 0xff) shl 8)
            source += 2
            val matchLength =
                expanded((token and 15) + 4, token and 15 == 15, MAX_LZ4_BLOCK - destination)
            if (offset > destination)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            if (offset == 0) {
                Arrays.fill(output, destination, destination + matchLength, 0.toByte())
            } else {
                for (index in 0 until matchLength) {
                    if ((index and 0xffff) == 0) checkpoint.check()
                    output[destination + index] = output[destination + index - offset]
                }
            }
            destination += matchLength
        }
        return Lz4Block(output, destination)
    }

    /**
     * Allows only zero padding after a completed frame and identifies trailing compressed frames as
     * unsupported.
     */
    private fun verifyPadding(cursor: Cursor, format: DetectedFormat, streaming: Boolean) {
        var zeros = 0L
        while (cursor.remaining > 0L) {
            val byte = cursor.readByte()
            if (byte != 0) {
                if (zeros == 0L &&
                    format == DetectedFormat.GZIP &&
                    byte == 0x1f &&
                    cursor.remaining > 0L &&
                    cursor.readByte() == 0x8b)
                    problem(SourceState.FORMAT_UNSUPPORTED, "input.compression_unsupported")
                if (zeros == 0L &&
                    format == DetectedFormat.LZ4_LEGACY &&
                    (byte == 0x02 || byte == 0x04) &&
                    cursor.remaining >= 3) {
                    val magic =
                        byte.toLong() or
                            (cursor.readByte().toLong() shl 8) or
                            (cursor.readByte().toLong() shl 16) or
                            (cursor.readByte().toLong() shl 24)
                    if (magic == LEGACY_LZ4_MAGIC || magic == MODERN_LZ4_MAGIC)
                        problem(SourceState.FORMAT_UNSUPPORTED, "input.compression_unsupported")
                }
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            }
            zeros++
            if (!streaming && zeros > MAX_PADDING_BYTES)
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
        }
    }

    /** Throws a compressed-image problem with the supplied state and stable reason. */
    private fun problem(state: SourceState, reason: String): Nothing =
        throw CompressedKernelProblem(state, reason)

    /** Grows an owned decoded image buffer up to its configured maximum. */
    private class GrowingImage(private val maximum: Int) {
        private var bytes = ByteArray(minOf(65_536, maximum))
        var size: Int = 0
            private set

        /**
         * Appends a source slice, growing storage as needed and enforcing the maximum output size.
         */
        fun append(source: ByteArray, offset: Int, count: Int) {
            if (count > maximum - size)
                problem(SourceState.LIMIT_EXCEEDED, "input.compressed_limit")
            val needed = size + count
            if (needed > bytes.size) {
                var capacity = maxOf(1, bytes.size)
                while (capacity < needed) capacity = minOf(maximum, maxOf(needed, capacity * 2))
                bytes = bytes.copyOf(capacity)
            }
            source.copyInto(bytes, size, offset, offset + count)
            size = needed
        }

        /** Returns the accumulated bytes and size with the compressed input length consumed. */
        fun finish(consumed: Long) = DecodedKernelImage(bytes, size, consumed)
    }

    /**
     * Reads a bounded compressed source range in checkpointed chunks and tracks the cursor
     * position.
     */
    private class Cursor(
        private val source: SourceReader,
        private val offset: Long,
        private val length: Long,
        private val checkpoint: OperationCheckpoint
    ) {
        private val chunk = ByteArray(65_536)
        private var index = 0
        private var buffered = 0
        var position = 0L
            private set

        val remaining: Long
            get() = length - position

        init {
            if (offset < 0 || length < 0 || offset > source.size || length > source.size - offset)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
        }

        /**
         * Fills the cursor buffer from the next available source range, failing at end of input.
         */
        private fun fill() {
            checkpoint.check()
            if (remaining == 0L) problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            buffered = minOf(chunk.size.toLong(), remaining).toInt()
            source.readInto(offset + position, ByteBuffer.wrap(chunk, 0, buffered))
            index = 0
        }

        /**
         * Returns buffered bytes remaining, filling from the source when the current chunk is
         * exhausted.
         */
        fun bufferAvailable(): Int {
            if (index == buffered) fill()
            return buffered - index
        }

        /** Returns the cursor backing buffer for decoder input. */
        fun buffer(): ByteArray = chunk

        /** Returns the index of the next unread byte in the cursor buffer. */
        fun bufferOffset(): Int = index

        /** Advances the cursor by the number of bytes consumed from its current buffer. */
        fun advance(count: Int) {
            index += count
            position += count
        }

        /** Rewinds consumed bytes within the current cursor buffer. */
        fun rewind(count: Int) {
            if (count < 0 || count > index)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            index -= count
            position -= count
        }

        /** Reads the next unsigned byte and advances the cursor position. */
        fun readByte(): Int {
            checkpoint.check()
            if (index == buffered) fill()
            position++
            return chunk[index++].toInt() and 0xff
        }

        /** Reads four bytes as an unsigned little-endian 32-bit value. */
        fun readU32Le(): Long {
            var value = 0L
            for (index in 0..3) value = value or (readByte().toLong() shl (index * 8))
            return value
        }

        /**
         * Copies the requested destination length from the bounded input, failing if it exceeds the
         * remaining range.
         */
        fun readInto(destination: ByteArray) {
            if (destination.size.toLong() > remaining)
                problem(SourceState.SOURCE_CORRUPT, "input.compressed_corrupt")
            var copied = 0
            while (copied < destination.size) {
                checkpoint.check()
                val count = minOf(bufferAvailable(), destination.size - copied)
                chunk.copyInto(destination, copied, index, index + count)
                advance(count)
                copied += count
            }
        }
    }
}
