/*
 * Decodes Devicetree `reg`, memory-node, reserved-memory, and compatible properties.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree

import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtParser
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Strict decoders for properties whose schema is defined by Devicetree. */
internal object FdtValues {
    /** Stores a decoded unsigned base and size pair for one physical range. */
    internal data class Range(val base: Long, val size: Long)

    /**
     * Signals that a valid Devicetree property cannot be represented by the supported range model.
     */
    internal class Unrepresentable(val reason: String) : RuntimeException(reason)

    /** Pairs a device-tree node path with the physical ranges decoded from its `reg` property. */
    internal data class MemoryNode(val path: String, val ranges: List<Range>)

    /** Reads one big-endian 32-bit Devicetree cell from a property byte array. */
    private fun cell(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 255L) shl 24) or
            ((bytes[offset + 1].toLong() and 255L) shl 16) or
            ((bytes[offset + 2].toLong() and 255L) shl 8) or
            (bytes[offset + 3].toLong() and 255L)

    /** Returns the immediate parent path of a device-tree node. */
    private fun directParent(path: String): String {
        val slash = path.lastIndexOf('/')
        return if (slash <= 0) "/" else path.substring(0, slash)
    }

    /** Decodes `reg` using only its direct parent's cell declarations. */
    fun ranges(tree: FdtParser.Tree, path: String): List<Range> {
        val reg =
            tree.properties.firstOrNull { it.path == path && it.name == "reg" }
                ?: return emptyList()
        val parent = directParent(path)
        /** Reads a parent's cell-count property, using its format default when absent. */
        fun count(name: String, default: Int): Int {
            val property =
                tree.properties.firstOrNull { it.path == parent && it.name == name }
                    ?: return default
            if (property.bytes.size != 4) throw FdtParser.Malformed("fdt.cells.encoding")
            val value = cell(property.bytes, 0)
            if (value > 2 || (name == "#address-cells" && value == 0L))
                throw Unrepresentable("fdt.cells.unrepresentable")
            return value.toInt()
        }

        val addressCells = count("#address-cells", 2)
        val sizeCells = count("#size-cells", 1)
        if (sizeCells == 0) throw Unrepresentable("fdt.size_cells_zero_no_range")
        val stride = (addressCells + sizeCells) * 4
        if (reg.bytes.size % stride != 0) throw FdtParser.Malformed("fdt.reg.tuple")
        val result = ArrayList<Range>(reg.bytes.size / stride)
        for (offset in reg.bytes.indices step stride) {
            val base =
                if (addressCells == 2)
                    (cell(reg.bytes, offset) shl 32) or cell(reg.bytes, offset + 4)
                else cell(reg.bytes, offset)
            val sizeOffset = offset + addressCells * 4
            val size =
                if (sizeCells == 2)
                    (cell(reg.bytes, sizeOffset) shl 32) or cell(reg.bytes, sizeOffset + 4)
                else cell(reg.bytes, sizeOffset)
            if (java.lang.Long.compareUnsigned(base + size, base) < 0)
                throw FdtParser.Malformed("fdt.reg.overflow")
            result.add(Range(base, size))
        }
        return result
    }

    /** Finds root-level memory nodes with a memory device type and decodes their `reg` ranges. */
    fun memoryNodes(tree: FdtParser.Tree): List<MemoryNode> {
        val nodes = ArrayList<MemoryNode>()
        for (node in tree.nodes) {
            if (!isRootChild(node.path)) continue
            val name = node.path.substring(1)
            if (name != "memory" && !name.startsWith("memory@")) continue
            val deviceType =
                tree.properties.firstOrNull { it.path == node.path && it.name == "device_type" }
                    ?: continue
            if (!deviceTypeIsMemory(deviceType.bytes)) continue
            val reg =
                tree.properties.firstOrNull { it.path == node.path && it.name == "reg" } ?: continue
            if (reg.bytes.isEmpty()) continue
            nodes.add(MemoryNode(node.path, ranges(tree, node.path)))
        }
        return nodes
    }

    /**
     * Finds direct children of `/reserved-memory` with nonempty `reg` properties and decodes their
     * ranges.
     */
    fun reservedMemoryNodes(tree: FdtParser.Tree): List<MemoryNode> =
        tree.nodes
            .asSequence()
            .filter { node ->
                node.path.startsWith("/reserved-memory/") &&
                    node.path.substringAfter("/reserved-memory/").isNotEmpty() &&
                    '/' !in node.path.substringAfter("/reserved-memory/")
            }
            .filter { node ->
                tree.properties.any {
                    it.path == node.path && it.name == "reg" && it.bytes.isNotEmpty()
                }
            }
            .map { node -> MemoryNode(node.path, ranges(tree, node.path)) }
            .toList()

    /** Checks that a device-tree path names a direct child of the root node. */
    private fun isRootChild(path: String): Boolean =
        path.startsWith("/") && path.length > 1 && '/' !in path.substring(1)

    /** Recognizes the exact null-terminated ASCII `memory` device type value. */
    private fun deviceTypeIsMemory(bytes: ByteArray): Boolean =
        bytes.size == 7 &&
            bytes[6] == 0.toByte() &&
            bytes.copyOfRange(0, 6).contentEquals("memory".toByteArray(StandardCharsets.US_ASCII))

    /**
     * Decodes the null-separated compatible string list as strict UTF-8 and rejects malformed
     * encodings.
     */
    fun compatible(bytes: ByteArray): List<String> {
        if (bytes.isEmpty() || bytes.last() != 0.toByte())
            throw FdtParser.Malformed("fdt.compatible.termination")
        val values = ArrayList<String>()
        var start = 0
        for (index in bytes.indices) {
            if (bytes[index] != 0.toByte()) continue
            if (index == start) throw FdtParser.Malformed("fdt.compatible.empty")
            val value =
                try {
                    StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes, start, index - start))
                        .toString()
                } catch (_: CharacterCodingException) {
                    throw FdtParser.Malformed("fdt.compatible.encoding")
                }
            values.add(value)
            start = index + 1
        }
        return values
    }
}
