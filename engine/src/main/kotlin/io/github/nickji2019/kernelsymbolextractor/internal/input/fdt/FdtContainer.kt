/*
 * Provides zero-copy bounded readers for FDT containers and their child spans.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteBuffer

/** A validated FDT span in the root artifact's absolute file coordinates. */
internal data class FdtSpan(val offset: Long, val size: Long, val ordinal: Int) {
    init {
        require(offset >= 0 && size >= 0 && ordinal >= 0)
    }

    /** Wraps a raw FDT blob reader with the container's validated byte extent. */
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
    /** Wraps an FDT child span in a reader relative to the containing artifact. */
    fun reader(root: BoundedReader): BoundedReader = SliceReader(root, offset, size)
}

/** Reports malformed FDT container structure with its stable reason. */
internal class ContainerMalformed(val reason: String) : RuntimeException(reason)

/** Maps slice-relative reads onto a bounded range of the root artifact. */
internal class SliceReader(
    private val root: BoundedReader,
    private val start: Long,
    override val size: Long,
) : BoundedReader {
    init {
        if (start < 0 || size < 0 || start > root.size || size > root.size - start)
            throw ContainerMalformed("container.slice.range")
    }

    /** Reads from a slice while rejecting offsets outside its declared extent. */
    override fun readFully(offset: Long, length: Int): ByteBuffer {
        if (length < 1 || offset < 0 || offset > size || length.toLong() > size - offset)
            throw ContainerMalformed("container.slice.range")
        return root.readFully(start + offset, length)
    }

    override fun readInto(offset: Long, destination: ByteBuffer) {
        val length = destination.remaining()
        if (length < 1 || offset < 0 || offset > size || length.toLong() > size - offset)
            throw ContainerMalformed("container.slice.range")
        root.readInto(start + offset, destination)
    }
}

/** Copies a bounded reader range into a byte array. */
internal fun BoundedReader.bytes(offset: Long, length: Int): ByteArray {
    if (length < 1 || offset < 0 || offset > size || length.toLong() > size - offset)
        throw ContainerMalformed("container.range")
    val view: ByteBuffer = readFully(offset, length).asReadOnlyBuffer()
    return ByteArray(length).also(view::get)
}
