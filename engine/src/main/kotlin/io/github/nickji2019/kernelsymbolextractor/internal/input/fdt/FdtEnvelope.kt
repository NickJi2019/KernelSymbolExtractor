/*
 * Validates the FDT header envelope before structure or string blocks are parsed.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Fixed-header geometry for a bounded FDT; deliberately does not inspect structure tokens. */
internal data class FdtEnvelope(
    val totalSize: Long,
    val structureOffset: Long,
    val structureSize: Long,
    val stringsOffset: Long,
    val stringsSize: Long,
    val reserveOffset: Long,
    val version: Long,
    val lastCompatibleVersion: Long,
) {
    companion object {
        private const val HEADER_SIZE = 40L
        private const val MAGIC = 0xd00dfeedL

        /** Parses an FDT envelope from a bounded source and validates its header fields. */
        fun read(source: BoundedReader): FdtEnvelope {
            if (source.size < HEADER_SIZE) throw ContainerMalformed("fdt.header")
            val bytes = source.bytes(0, HEADER_SIZE.toInt())
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            if (u32(b, 0) != MAGIC) throw ContainerMalformed("fdt.header")
            val total = u32(b, 4)
            val structure = u32(b, 8)
            val strings = u32(b, 12)
            val reserve = u32(b, 16)
            val version = u32(b, 20)
            val last = u32(b, 24)
            val stringsSize = u32(b, 32)
            val structureSize = u32(b, 36)
            FdtHeaderGeometry.validate(
                    source.size,
                    total,
                    structure,
                    structureSize,
                    strings,
                    stringsSize,
                    reserve,
                    version,
                    last,
                    "fdt.version")
                ?.let { throw ContainerMalformed(it) }
            return FdtEnvelope(
                total, structure, structureSize, strings, stringsSize, reserve, version, last)
        }

        /** Reads a 32-bit unsigned value from the FDT header. */
        private fun u32(buffer: ByteBuffer, offset: Int): Long =
            buffer.getInt(offset).toLong() and 0xffff_ffffL
    }
}

/** Pure FDT fixed-header geometry shared by preparation and the legacy parser. */
internal object FdtHeaderGeometry {
    /**
     * Validates FDT header sizes, block offsets, overlap, and version compatibility, returning a
     * failure reason when invalid.
     */
    fun validate(
        sourceSize: Long,
        total: Long,
        structure: Long,
        structureSize: Long,
        strings: Long,
        stringsSize: Long,
        reserve: Long,
        version: Long,
        lastCompatible: Long,
        unsupportedVersionReason: String
    ): String? {
        val headerSize = 40L
        if (total < headerSize ||
            total > sourceSize ||
            structure < headerSize ||
            structure > total ||
            structureSize > total - structure ||
            strings < headerSize ||
            strings > total ||
            stringsSize > total - strings ||
            reserve < headerSize ||
            reserve > total - 16 ||
            structure % 4L != 0L ||
            reserve % 8L != 0L ||
            version < lastCompatible ||
            overlaps(structure, structure + structureSize, strings, strings + stringsSize))
            return "fdt.header"
        if (version < 17L || lastCompatible > 17L) return unsupportedVersionReason
        return null
    }

    /** Checks whether two half-open byte ranges overlap. */
    private fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean =
        aStart < bEnd && bStart < aEnd
}

/**
 * Uses the legacy FDT token grammar with a non-materializing visitor and exact NUL-bounded names.
 * Property values are advanced over but never read; this policy is used only during ELF discovery.
 */
internal object FdtStructureValidator {
    private val visitor =
        object : FdtParser.ScanVisitor {
            /** Reports whether this visitor needs node paths in callbacks. */
            override fun tracksPaths() = false

            /** Reports whether this visitor wants register tuples decoded from properties. */
            override fun scansRegTuples() = false

            /** Reports whether a property should be retained for this scan. */
            override fun wantsProperty(path: String, name: String) = false

            /** Receives the start of a node with its path and structure-block offset. */
            override fun node(path: String, tokenOffset: Long) = Unit

            /** Receives a property header before its value bytes are delivered. */
            override fun propertyBegin(
                path: String,
                name: String,
                byteLength: Long,
                valueOffset: Long
            ) = Unit

            /** Receives a bounded chunk of a property value and its property-relative offset. */
            override fun propertyChunk(
                path: String,
                name: String,
                propertyOffset: Long,
                bytes: ByteChunk
            ) = Unit

            /**
             * Receives metadata for one register tuple, including its cell widths and structure
             * offset.
             */
            override fun regTupleBegin(
                path: String,
                tupleIndex: Long,
                addressCells: Long,
                sizeCells: Long,
                byteLength: Long,
                tupleOffset: Long
            ) = Unit

            /** Receives a bounded chunk of one register tuple's bytes. */
            override fun regTupleChunk(
                path: String,
                tupleIndex: Long,
                tupleOffset: Long,
                bytes: ByteChunk
            ) = Unit

            /**
             * Reports that a register tuple could not be decoded and gives its source range and
             * reason.
             */
            override fun regTupleUnavailable(
                path: String,
                reason: String,
                valueOffset: Long,
                byteLength: Long
            ) = Unit
        }

    /**
     * Checks an FDT source's envelope and structural tokens without requiring a full tree result.
     */
    fun isValid(source: BoundedReader, checkpoint: OperationCheckpoint): Boolean =
        try {
            FdtParser(source, checkpoint, exactStringReads = true).scan(visitor)
            true
        } catch (_: FdtParser.Malformed) {
            false
        }
}
