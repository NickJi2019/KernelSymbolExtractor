package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteBuffer

/** A validated FDT span in the root artifact's absolute file coordinates. */
internal data class FdtSpan(val offset: Long, val size: Long, val ordinal: Int) {
    init {
        require(offset >= 0 && size >= 0 && ordinal >= 0)
    }

    fun reader(root: BoundedReader): BoundedReader = SliceReader(root, offset, size)
}

/** A table payload span that is not promoted to an FDT until its caller selects it. */
internal data class DeviceTreeTableEntry(
    val ordinal: Int,
    val offset: Long,
    val size: Long,
    val id: Long,
    val revision: Long,
    val custom: List<Long>,
) {
    fun reader(root: BoundedReader): BoundedReader = SliceReader(root, offset, size)
}

internal class ContainerMalformed(val reason: String) : RuntimeException(reason)

internal class SliceReader(
    private val root: BoundedReader,
    private val start: Long,
    override val size: Long,
) : BoundedReader {
    init {
        if (start < 0 || size < 0 || start > root.size || size > root.size - start)
            throw ContainerMalformed("container.slice.range")
    }

    override fun readFully(offset: Long, length: Int): ByteChunk {
        if (length < 1 || offset < 0 || offset > size || length.toLong() > size - offset)
            throw ContainerMalformed("container.slice.range")
        return root.readFully(start + offset, length)
    }
}

internal fun BoundedReader.bytes(offset: Long, length: Int): ByteArray {
    if (length < 1 || offset < 0 || offset > size || length.toLong() > size - offset)
        throw ContainerMalformed("container.range")
    val view: ByteBuffer = readFully(offset, length).asReadOnlyBuffer()
    return ByteArray(length).also(view::get)
}
