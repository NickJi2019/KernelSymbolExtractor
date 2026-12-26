package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** A positional, bounded FDT parser. No bytes borrowed from the source escape the call. */
internal class FdtParser(
    private val source: BoundedReader,
    private val checkpoint: OperationCheckpoint,
    private val exactStringReads: Boolean = false,
) {
    constructor(source: BoundedReader, checkpoint: OperationCheckpoint) :
            this(source, checkpoint, false)

    internal data class Property(val path: String, val name: String, val bytes: ByteArray, val offset: Long)
    internal data class Node(val path: String, val offset: Long)
    internal data class Tree(val properties: List<Property>, val nodes: List<Node>, val totalSize: Long) {
        val nodePaths: List<String> get() = nodes.map(Node::path)
    }

    internal class Malformed(val reason: String) : RuntimeException(reason)
    internal class OutputCapacity(val reason: String) : RuntimeException(reason)

    internal interface ScanVisitor {
        fun tracksPaths(): Boolean = true
        fun wantsProperty(path: String, name: String): Boolean = true
        fun scansRegTuples(): Boolean = true
        fun node(path: String, tokenOffset: Long)
        fun propertyBegin(path: String, name: String, byteLength: Long, valueOffset: Long)
        fun propertyChunk(path: String, name: String, propertyOffset: Long, bytes: ByteChunk)
        fun regTupleBegin(
            path: String, tupleIndex: Long, addressCells: Long, sizeCells: Long,
            byteLength: Long, tupleOffset: Long
        )

        fun regTupleChunk(path: String, tupleIndex: Long, tupleOffset: Long, bytes: ByteChunk)
        fun regTupleUnavailable(path: String, reason: String, valueOffset: Long, byteLength: Long)
    }

    private data class ScanFrame(
        val path: String,
        val children: MutableSet<String> = HashSet(),
        val properties: MutableSet<String> = HashSet(),
        var childrenStarted: Boolean = false,
        var addressCells: Long? = null,
        var sizeCells: Long? = null,
    )

    /** Validates and emits a bounded FDT in token preorder without retaining its tree or values. */
    fun scan(visitor: ScanVisitor): Long {
        requireNotNull(visitor)
        if (source.size < 40 || word(0) != 0xd00dfeedL) throw Malformed("fdt.header")
        val total = word(4)
        val struct = word(8)
        val strings = word(12)
        val reserve = word(16)
        val version = word(20)
        val lastCompatible = word(24)
        val stringsSize = word(32)
        val structSize = word(36)
        FdtHeaderGeometry.validate(
            source.size, total, struct, structSize, strings, stringsSize,
            reserve, version, lastCompatible, "fdt.header"
        )?.let { throw Malformed(it) }
        var reserveEnd = reserve
        var reserveTerminated = false
        while (reserveEnd <= total - 16) {
            checkpoint.check()
            val recordEnd = reserveEnd + 16
            if (exactStringReads && (overlaps(reserveEnd, recordEnd, struct, struct + structSize) ||
                        overlaps(reserveEnd, recordEnd, strings, strings + stringsSize))
            )
                throw Malformed("fdt.reserve")
            val address = word(reserveEnd) or word(reserveEnd + 4)
            val size = word(reserveEnd + 8) or word(reserveEnd + 12)
            reserveEnd = recordEnd
            if (address == 0L && size == 0L) {
                reserveTerminated = true
                break
            }
        }
        if (!reserveTerminated || !exactStringReads &&
            (overlaps(reserve, reserveEnd, struct, struct + structSize) ||
                    overlaps(reserve, reserveEnd, strings, strings + stringsSize))
        )
            throw Malformed("fdt.reserve")
        val structEnd = struct + structSize
        val stringsEnd = strings + stringsSize
        val stack = ArrayList<ScanFrame>()
        var pos = struct
        var rootSeen = false
        var finished = false
        while (pos < structEnd) {
            checkpoint.check()
            if (structEnd - pos < 4) throw Malformed("fdt.token")
            val token = word(pos)
            pos += 4
            when (token) {
                1L -> {
                    val tokenOffset = pos - 4
                    val (name, next) = boundedString(pos, structEnd)
                    val frame = if (stack.isEmpty()) {
                        if (name.isNotEmpty() || rootSeen) throw Malformed("fdt.root")
                        rootSeen = true
                        ScanFrame(if (visitor.tracksPaths()) "/" else "")
                    } else {
                        val parent = stack.last()
                        if (name.isEmpty() || name == "." || name == ".." || '/' in name ||
                            !parent.children.add(name)
                        ) throw Malformed("fdt.node")
                        parent.childrenStarted = true
                        ScanFrame(
                            if (!visitor.tracksPaths()) "" else
                                if (parent.path == "/") "/$name" else parent.path + "/" + name
                        )
                    }
                    stack.add(frame)
                    visitor.node(frame.path, tokenOffset)
                    pos = align4(next)
                }

                2L -> {
                    if (stack.isEmpty()) throw Malformed("fdt.node")
                    stack.removeAt(stack.lastIndex)
                }

                3L -> {
                    if (stack.isEmpty() || pos > structEnd - 8) throw Malformed("fdt.property")
                    val current = stack.last()
                    if (current.childrenStarted) throw Malformed("fdt.property.order")
                    val byteLength = word(pos)
                    val nameOffset = word(pos + 4)
                    pos += 8
                    if (nameOffset >= stringsSize || byteLength > structEnd - pos)
                        throw Malformed("fdt.property")
                    val (name, _) = boundedString(strings + nameOffset, stringsEnd)
                    if (name.isEmpty() || !current.properties.add(name)) throw Malformed("fdt.property")
                    val valueOffset = pos
                    visitor.propertyBegin(current.path, name, byteLength, valueOffset)
                    val streamValue = visitor.wantsProperty(current.path, name)
                    var filled = 0L
                    var cellPrefix = ByteArray(0)
                    val cellRelevant = visitor.scansRegTuples() &&
                            (name == "#address-cells" || name == "#size-cells")
                    while (filled < byteLength) {
                        checkpoint.check()
                        val count = minOf(ByteChunk.MAX_BYTES.toLong(), byteLength - filled).toInt()
                        if (streamValue || cellRelevant && filled == 0L) {
                            val window = source.readFully(pos + filled, count)
                            if (streamValue) visitor.propertyChunk(
                                current.path, name, filled,
                                ByteChunk.copyOf(window.asReadOnlyBuffer())
                            )
                            if (cellRelevant && filled == 0L) {
                                val view = window.asReadOnlyBuffer()
                                val wanted = minOf(4, view.remaining())
                                cellPrefix = ByteArray(wanted).also(view::get)
                            }
                        }
                        filled += count
                    }
                    if (cellRelevant) {
                        val value = if (byteLength != 4L || cellPrefix.size != 4) null
                        else ByteBuffer.wrap(cellPrefix).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL
                        if (name == "#address-cells") current.addressCells = value
                        else current.sizeCells = value
                    }
                    if (visitor.scansRegTuples() && name == "reg") {
                        // Empty reg properties have no tuple shape to calculate. In particular,
                        // their direct-parent cell declarations do not need to fit an Int.
                        if (byteLength > 0L) {
                            val parent = stack.getOrNull(stack.lastIndex - 1)
                            val malformedAddress = parent?.properties?.contains("#address-cells") == true &&
                                    parent.addressCells == null
                            val malformedSize = parent?.properties?.contains("#size-cells") == true &&
                                    parent.sizeCells == null
                            val addressCells = if (parent == null) 2L else parent.addressCells ?: 2L
                            val sizeCells = if (parent == null) 1L else parent.sizeCells ?: 1L
                            val unavailable = when {
                                malformedAddress || malformedSize -> "fdt.cells.encoding"
                                addressCells == 0L && sizeCells == 0L -> "fdt.reg.zero_stride"
                                else -> null
                            }
                            val strideCells = if (unavailable == null) Math.addExact(addressCells, sizeCells) else 0L
                            val stride = if (unavailable == null) Math.multiplyExact(strideCells, 4L) else 0L
                            val reason = unavailable ?: if (byteLength % stride != 0L) "fdt.reg.tuple" else null
                            if (reason != null) visitor.regTupleUnavailable(
                                current.path, reason,
                                valueOffset, byteLength
                            )
                            else {
                                val tuples = byteLength / stride
                                var tupleIndex = 0L
                                while (tupleIndex < tuples) {
                                    checkpoint.check()
                                    val tupleStart = checkedAdd(valueOffset, checkedMultiply(tupleIndex, stride))
                                    visitor.regTupleBegin(
                                        current.path, tupleIndex, addressCells,
                                        sizeCells, stride, tupleStart
                                    )
                                    var tupleFilled = 0L
                                    while (tupleFilled < stride) {
                                        checkpoint.check()
                                        val count = minOf(ByteChunk.MAX_BYTES.toLong(), stride - tupleFilled).toInt()
                                        val window = ByteChunk.copyOf(
                                            source.readFully(tupleStart + tupleFilled, count)
                                                .asReadOnlyBuffer()
                                        )
                                        visitor.regTupleChunk(current.path, tupleIndex, tupleFilled, window)
                                        tupleFilled += count
                                    }
                                    if (tupleIndex == Long.MAX_VALUE) throw OutputCapacity("resource.output_capacity")
                                    tupleIndex++
                                }
                            }
                        }
                    }
                    pos = align4(checkedAdd(pos, byteLength))
                }

                4L -> Unit
                9L -> {
                    if (stack.isNotEmpty() || pos != structEnd || !rootSeen) throw Malformed("fdt.end")
                    finished = true
                }

                else -> throw Malformed("fdt.token")
            }
            if (finished) break
        }
        if (!finished) throw Malformed("fdt.end")
        return total
    }

    private fun checkedAdd(left: Long, right: Long): Long = try {
        Math.addExact(left, right)
    } catch (_: ArithmeticException) {
        throw Malformed("fdt.range")
    }

    private fun checkedMultiply(left: Long, right: Long): Long = try {
        Math.multiplyExact(left, right)
    } catch (_: ArithmeticException) {
        throw OutputCapacity("resource.output_capacity")
    }

    private fun word(offset: Long): Long {
        val bytes = read(offset, 4)
        return ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL
    }

    private fun read(offset: Long, length: Int): ByteArray {
        checkpoint.check()
        if (length < 1 || length > ByteChunk.MAX_BYTES || offset < 0 || offset > source.size ||
            length.toLong() > source.size - offset
        ) throw Malformed("fdt.range")
        val view = source.readFully(offset, length).asReadOnlyBuffer()
        return ByteArray(length).also(view::get)
    }

    private fun boundedString(start: Long, end: Long): Pair<String, Long> {
        if (start >= end) throw Malformed("fdt.string.unterminated")
        var pos = start
        val output = java.io.ByteArrayOutputStream()
        if (exactStringReads) {
            while (pos < end) {
                checkpoint.check()
                val value = read(pos, 1)[0].toInt() and 255
                if (value == 0) return decode(output.toByteArray()) to (pos + 1)
                output.write(value)
                pos++
            }
            throw Malformed("fdt.string.unterminated")
        }
        while (pos < end) {
            checkpoint.check()
            val count = minOf(4096L, end - pos).toInt()
            val data = read(pos, count)
            val nul = data.indexOf(0)
            if (nul >= 0) {
                output.write(data, 0, nul)
                return decode(output.toByteArray()) to (pos + nul + 1)
            }
            output.write(data)
            pos += count
        }
        throw Malformed("fdt.string.unterminated")
    }

    private fun decode(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        throw Malformed("fdt.string.encoding")
    }

    private fun align4(value: Long): Long {
        if (value > Long.MAX_VALUE - 3) throw Malformed("fdt.range")
        return (value + 3) and -4L
    }

    fun parse(selectedProperties: Set<Pair<String, String>>? = null): Tree {
        val nodes = ArrayList<Node>()
        val properties = ArrayList<Property>()
        var activePath: String? = null
        var activeName: String? = null
        var activeBytes: ByteArray? = null
        var activeOffset = 0L
        val total = scan(object : ScanVisitor {
            override fun wantsProperty(path: String, name: String): Boolean =
                selectedProperties == null || (path to name) in selectedProperties

            override fun scansRegTuples(): Boolean = false

            override fun node(path: String, tokenOffset: Long) {
                nodes.add(Node(path, tokenOffset))
            }

            override fun propertyBegin(path: String, name: String, byteLength: Long, valueOffset: Long) {
                activePath = null
                activeName = null
                activeBytes = null
                if (!wantsProperty(path, name)) return
                if (byteLength > Int.MAX_VALUE) throw OutputCapacity("resource.output_capacity")
                val data = ByteArray(byteLength.toInt())
                activePath = path
                activeName = name
                activeBytes = data
                activeOffset = valueOffset
                properties.add(Property(path, name, data, valueOffset))
            }

            override fun propertyChunk(path: String, name: String, propertyOffset: Long, bytes: ByteChunk) {
                val data = activeBytes ?: return
                val view = bytes.asReadOnlyBuffer()
                view.get(data, propertyOffset.toInt(), view.remaining())
            }

            override fun regTupleBegin(
                path: String, tupleIndex: Long, addressCells: Long,
                sizeCells: Long, byteLength: Long, tupleOffset: Long
            ) = Unit

            override fun regTupleChunk(
                path: String, tupleIndex: Long, tupleOffset: Long,
                bytes: ByteChunk
            ) = Unit

            override fun regTupleUnavailable(
                path: String, reason: String, valueOffset: Long,
                byteLength: Long
            ) = Unit
        })
        return Tree(properties, nodes, total)
    }

    private fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean =
        aStart < bEnd && bStart < aEnd
}
