package io.github.nickji2019.kernelsymbolextractor.internal.format.elf

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Shared ELF section representation and byte geometry; no source or fact selection. */
internal object ElfSectionCodec {
    internal const val SECTION_BYTES = 64

    internal data class Section(
        val name: Long, val type: Long, val flags: Long,
        val address: Long, val offset: Long, val size: Long, val link: Long,
        val info: Long, val alignment: Long, val entrySize: Long
    )

    internal fun section(table: ByteBuffer, index: Int, order: ByteOrder): Section {
        val offset = index * SECTION_BYTES
        val view = table.duplicate().order(order)
        return Section(
            unsignedInt(view, offset), unsignedInt(view, offset + 4),
            view.getLong(offset + 8), view.getLong(offset + 16), view.getLong(offset + 24),
            view.getLong(offset + 32), unsignedInt(view, offset + 40),
            unsignedInt(view, offset + 44), view.getLong(offset + 48), view.getLong(offset + 56)
        )
    }

    internal fun unsignedByte(buffer: ByteBuffer, index: Int): Int = buffer.get(index).toInt() and 0xff
    internal fun unsignedShort(buffer: ByteBuffer, index: Int): Int = buffer.getShort(index).toInt() and 0xffff
    internal fun unsignedInt(buffer: ByteBuffer, index: Int): Long = buffer.getInt(index).toLong() and 0xffff_ffffL

    internal fun inside(offset: Long, length: Long, total: Long): Boolean =
        offset >= 0 && length >= 0 && offset <= total && length <= total - offset
}
