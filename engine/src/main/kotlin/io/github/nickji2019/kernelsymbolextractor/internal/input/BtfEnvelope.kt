package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteBuffer

/** Checks one bounded BTF envelope. Discovery order and recovery belong to the caller. */
internal object BtfEnvelope {
    const val MAGIC_LOW = 0x9f
    const val MAGIC_HIGH = 0xeb

    /** Represents a byte range in a source or converted image. */
    internal data class ByteSpan(val offset: Long, val length: Long)

    /** Describes a BTF candidate span and the byte ranges inspected to establish it. */
    internal data class Span(
        val sourceOffset: Long,
        val imageOffset: Long,
        val length: Long,
        val endianness: Endianness,
        val checked: List<ByteSpan> = emptyList()
    )

    /** Represents a candidate discovered while scanning for BTF. */
    internal sealed interface Candidate {
        /** Indicates bytes that do not form a BTF table candidate. */
        data object Noise : Candidate

        /** Carries the location of a structurally valid BTF table candidate. */
        data class Valid(val span: Span) : Candidate

        /**
         * Carries an invalid candidate's reason, checked ranges, unknown ranges, and proven
         * envelope boundary.
         */
        data class Invalid(
            val code: StableCode,
            val checked: List<ByteSpan>,
            val unknown: List<ByteSpan>,
            val provenEnvelopeEnd: Long?
        ) : Candidate
    }

    /** Inspects one potential BTF table and classifies its envelope and internal ranges. */
    internal fun inspect(
        source: BoundedReader,
        imageOffset: Long,
        imageSize: Long,
        relativeOffset: Long,
        requireAlignedTypeLength: Boolean = false
    ): Candidate {
        val checked = ArrayList<ByteSpan>()
        var provenEnvelopeEnd: Long? = null
        /** Returns byte spans whose contents could not be established by the inspection. */
        fun unknown(): List<ByteSpan> {
            val limit = imageSize - relativeOffset
            var cursor = 0L
            val gaps = ArrayList<ByteSpan>()
            for (span in checked.sortedBy { it.offset }) {
                if (span.offset > cursor) gaps += ByteSpan(cursor, span.offset - cursor)
                cursor = maxOf(cursor, Math.addExact(span.offset, span.length))
            }
            if (cursor < limit) gaps += ByteSpan(cursor, limit - cursor)
            return gaps
        }

        /** Creates an invalid-candidate result using the supplied reason code. */
        fun invalid(code: String = "btf.malformed") =
            Candidate.Invalid(StableCode(code), checked.toList(), unknown(), provenEnvelopeEnd)
        if (relativeOffset < 0 || relativeOffset >= imageSize) return invalid()
        val available = imageSize - relativeOffset
        if (available < 4) {
            if (available > 0) checked += ByteSpan(0, available)
            return invalid()
        }
        val signature =
            source.readFully(Math.addExact(imageOffset, relativeOffset), 4).asReadOnlyBuffer()
        checked += ByteSpan(0, 4)
        if (!hasMagic(signature, 0)) return invalid()
        val little = (signature.get(0).toInt() and 0xff) == MAGIC_LOW
        if ((signature.get(2).toInt() and 0xff) != 1 || (signature.get(3).toInt() and 0xff) != 0)
            return invalid("btf.kind_unsupported")
        /** Reads a 32-bit little-endian word from the current candidate buffer. */
        fun word(offset: Int): Long {
            val bytes =
                source
                    .readFully(
                        Math.addExact(imageOffset, Math.addExact(relativeOffset, offset.toLong())),
                        4)
                    .asReadOnlyBuffer()
            checked += ByteSpan(offset.toLong(), 4)
            var value = 0L
            for (index in 0..3) {
                val byte = bytes.get(index).toLong() and 0xffL
                value = value or (byte shl (if (little) index * 8 else (3 - index) * 8))
            }
            return value
        }
        if (available < 24) return invalid()
        val headerLength = word(4)
        val typeOffset = word(8)
        val typeLength = word(12)
        val stringOffset = word(16)
        val stringLength = word(20)
        if (typeOffset > available && stringOffset > available) return Candidate.Noise
        if (headerLength < 24L ||
            typeOffset % 4L != 0L ||
            requireAlignedTypeLength && typeLength % 4L != 0L ||
            stringLength < 1L)
            return invalid()
        val typeStart: Long
        val typeEnd: Long
        val stringStart: Long
        val stringEnd: Long
        try {
            typeStart = Math.addExact(headerLength, typeOffset)
            typeEnd = Math.addExact(typeStart, typeLength)
            stringStart = Math.addExact(headerLength, stringOffset)
            stringEnd = Math.addExact(stringStart, stringLength)
        } catch (_: ArithmeticException) {
            return invalid()
        }
        if (typeEnd > stringStart ||
            stringEnd > available ||
            typeEnd > available ||
            stringEnd <= headerLength)
            return invalid()
        provenEnvelopeEnd = maxOf(typeEnd, stringEnd)
        val absoluteStringStart = imageOffset + relativeOffset + stringStart
        checked += ByteSpan(stringStart, 1)
        val firstStringByte =
            source.readFully(absoluteStringStart, 1).asReadOnlyBuffer().get(0).toInt()
        checked += ByteSpan(stringStart + stringLength - 1, 1)
        val finalStringByte =
            source
                .readFully(absoluteStringStart + stringLength - 1, 1)
                .asReadOnlyBuffer()
                .get(0)
                .toInt()
        if (firstStringByte != 0 || finalStringByte != 0) return invalid()
        return Candidate.Valid(
            Span(
                imageOffset + relativeOffset,
                relativeOffset,
                maxOf(typeEnd, stringEnd),
                if (little) Endianness.LITTLE else Endianness.BIG,
                checked.toList()))
    }

    /** Checks whether the BTF magic bytes occur at the specified buffer offset. */
    fun hasMagic(bytes: ByteBuffer, offset: Int): Boolean {
        if (offset + 1 >= bytes.remaining()) return false
        val first = bytes.get(offset).toInt() and 0xff
        val second = bytes.get(offset + 1).toInt() and 0xff
        return (first == MAGIC_LOW && second == MAGIC_HIGH) || (first == MAGIC_HIGH && second == MAGIC_LOW)
    }
}
