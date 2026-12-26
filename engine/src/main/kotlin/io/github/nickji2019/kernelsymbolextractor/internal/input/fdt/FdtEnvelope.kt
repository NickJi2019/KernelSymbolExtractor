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
                source.size, total, structure, structureSize, strings,
                stringsSize, reserve, version, last, "fdt.version"
            )?.let { throw ContainerMalformed(it) }
            return FdtEnvelope(
                total, structure, structureSize, strings, stringsSize,
                reserve, version, last
            )
        }

        private fun u32(buffer: ByteBuffer, offset: Int): Long =
            buffer.getInt(offset).toLong() and 0xffff_ffffL
    }
}

/** Pure FDT fixed-header geometry shared by preparation and the legacy parser. */
internal object FdtHeaderGeometry {
    fun validate(
        sourceSize: Long, total: Long, structure: Long, structureSize: Long,
        strings: Long, stringsSize: Long, reserve: Long, version: Long, lastCompatible: Long,
        unsupportedVersionReason: String
    ): String? {
        val headerSize = 40L
        if (total < headerSize || total > sourceSize ||
            structure < headerSize || structure > total || structureSize > total - structure ||
            strings < headerSize || strings > total || stringsSize > total - strings ||
            reserve < headerSize || reserve > total - 16 || structure % 4L != 0L ||
            reserve % 8L != 0L || version < lastCompatible ||
            overlaps(structure, structure + structureSize, strings, strings + stringsSize)
        )
            return "fdt.header"
        if (version < 17L || lastCompatible > 17L) return unsupportedVersionReason
        return null
    }

    private fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean =
        aStart < bEnd && bStart < aEnd
}

/**
 * Uses the legacy FDT token grammar with a non-materializing visitor and exact NUL-bounded names.
 * Property values are advanced over but never read; this policy is used only during ELF discovery.
 */
internal object FdtStructureValidator {
    private val visitor = object : FdtParser.ScanVisitor {
        override fun tracksPaths() = false
        override fun scansRegTuples() = false
        override fun wantsProperty(path: String, name: String) = false
        override fun node(path: String, tokenOffset: Long) = Unit
        override fun propertyBegin(path: String, name: String, byteLength: Long, valueOffset: Long) = Unit
        override fun propertyChunk(path: String, name: String, propertyOffset: Long, bytes: ByteChunk) = Unit
        override fun regTupleBegin(
            path: String, tupleIndex: Long, addressCells: Long, sizeCells: Long,
            byteLength: Long, tupleOffset: Long
        ) = Unit

        override fun regTupleChunk(
            path: String, tupleIndex: Long, tupleOffset: Long,
            bytes: ByteChunk
        ) = Unit

        override fun regTupleUnavailable(path: String, reason: String, valueOffset: Long, byteLength: Long) = Unit
    }

    fun isValid(source: BoundedReader, checkpoint: OperationCheckpoint): Boolean = try {
        FdtParser(source, checkpoint, exactStringReads = true).scan(visitor)
        true
    } catch (_: FdtParser.Malformed) {
        false
    }
}
