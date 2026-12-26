package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.FdtValues
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FdtParserTest {
    private fun image(duplicate: Boolean = false): ByteArray {
        val structure = ByteBuffer.allocate(128).order(ByteOrder.BIG_ENDIAN)
        structure.putInt(1).putInt(0) // root
        structure.putInt(1).put("memory@0".toByteArray()).put(0)
        while (structure.position() % 4 != 0) structure.put(0)
        repeat(if (duplicate) 2 else 1) {
            structure.putInt(3).putInt(4).putInt(0).putInt(0x01020304)
        }
        structure.putInt(2).putInt(2).putInt(9)
        val structSize = structure.position()
        val strings = "reg\u0000".toByteArray()
        val structOffset = 56
        val stringsOffset = structOffset + structSize
        val header = ByteBuffer.allocate(stringsOffset + strings.size).order(ByteOrder.BIG_ENDIAN)
        header.putInt(0xd00dfeed.toInt()).putInt(header.capacity())
            .putInt(structOffset).putInt(stringsOffset).putInt(40)
            .putInt(17).putInt(16).putInt(0).putInt(strings.size).putInt(structSize)
        header.position(40).putLong(0).putLong(0)
        header.position(structOffset).put(structure.array(), 0, structSize).put(strings)
        return header.array()
    }

    private fun parse(bytes: ByteArray, selected: Set<Pair<String, String>>? = null): FdtParser.Tree {
        val reader = object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk = ByteChunk.copyOf(
                ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
            )
        }
        return parse(reader, selected)
    }

    private fun parse(reader: BoundedReader, selected: Set<Pair<String, String>>? = null) =
        FdtParser(reader, OperationCheckpoint()).parse(selected)

    private fun imageWithReg(
        addressCells: Long, sizeCells: Long, reg: ByteArray,
        invalidAddressCells: Boolean = false
    ): ByteArray {
        val strings = "#address-cells\u0000#size-cells\u0000reg\u0000".toByteArray()
        val addressName = 0
        val sizeName = "#address-cells\u0000".toByteArray().size
        val regName = sizeName + "#size-cells\u0000".toByteArray().size
        val structure = ByteBuffer.allocate(128 + reg.size).order(ByteOrder.BIG_ENDIAN)
        structure.putInt(1).putInt(0)
        structure.putInt(3).putInt(if (invalidAddressCells) 3 else 4).putInt(addressName)
        if (invalidAddressCells) structure.put(byteArrayOf(1, 2, 3)) else structure.putInt(addressCells.toInt())
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(3).putInt(4).putInt(sizeName).putInt(sizeCells.toInt())
        structure.putInt(1).put("device\u0000".toByteArray())
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(3).putInt(reg.size).putInt(regName).put(reg)
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(2)
        structure.putInt(1).put("later\u0000".toByteArray())
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(2).putInt(2).putInt(9)
        val structSize = structure.position()
        val structOffset = 56
        val stringsOffset = structOffset + structSize
        val bytes = ByteBuffer.allocate(stringsOffset + strings.size).order(ByteOrder.BIG_ENDIAN)
        bytes.putInt(0xd00dfeed.toInt()).putInt(bytes.capacity()).putInt(structOffset)
            .putInt(stringsOffset).putInt(40).putInt(17).putInt(16).putInt(0)
            .putInt(strings.size).putInt(structSize)
        bytes.position(40).putLong(0).putLong(0)
        bytes.position(structOffset).put(structure.array(), 0, structSize).put(strings)
        return bytes.array()
    }

    private class RecordingScanVisitor : FdtParser.ScanVisitor {
        val nodePaths = mutableListOf<String>()
        val propertyBegins = mutableListOf<Triple<String, String, Long>>()
        val propertyValueOffsets = mutableMapOf<Pair<String, String>, Long>()
        val propertyChunks = mutableListOf<Triple<String, String, Pair<Long, ByteArray>>>()
        val tupleBegins = mutableListOf<Triple<Long, Long, Long>>()
        val tupleChunks = mutableListOf<Pair<Long, ByteArray>>()
        val tupleUnavailable = mutableListOf<Triple<String, String, Long>>()

        override fun node(path: String, tokenOffset: Long) {
            nodePaths += path
        }

        override fun propertyBegin(path: String, name: String, byteLength: Long, valueOffset: Long) {
            propertyBegins += Triple(path, name, byteLength)
            propertyValueOffsets[path to name] = valueOffset
        }

        override fun propertyChunk(path: String, name: String, propertyOffset: Long, bytes: ByteChunk) {
            propertyChunks += Triple(path, name, propertyOffset to ByteArray(bytes.size()).also {
                bytes.asReadOnlyBuffer().get(it)
            })
        }

        override fun regTupleBegin(
            path: String, tupleIndex: Long, addressCells: Long, sizeCells: Long,
            byteLength: Long, tupleOffset: Long
        ) {
            tupleBegins += Triple(tupleIndex, byteLength, tupleOffset)
        }

        override fun regTupleChunk(path: String, tupleIndex: Long, tupleOffset: Long, bytes: ByteChunk) {
            tupleChunks += tupleOffset to ByteArray(bytes.size()).also {
                bytes.asReadOnlyBuffer().get(it)
            }
        }

        override fun regTupleUnavailable(path: String, reason: String, valueOffset: Long, byteLength: Long) {
            tupleUnavailable += Triple(path, reason, valueOffset)
        }
    }

    private fun scan(bytes: ByteArray, visitor: FdtParser.ScanVisitor) {
        val reader = object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk = ByteChunk.copyOf(
                ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
            )
        }
        FdtParser(reader, OperationCheckpoint()).scan(visitor)
    }

    private fun imageWithShortTokenTail(tailBytes: Int): ByteArray {
        require(tailBytes in 1..3)
        val original = image()
        val oldStringsOffset = ByteBuffer.wrap(original).order(ByteOrder.BIG_ENDIAN).getInt(12)
        val oldStructSize = ByteBuffer.wrap(original).order(ByteOrder.BIG_ENDIAN).getInt(36)
        val structOffset = ByteBuffer.wrap(original).order(ByteOrder.BIG_ENDIAN).getInt(8)
        val result = ByteArray(original.size + tailBytes)
        original.copyInto(result, endIndex = oldStringsOffset)
        original.copyInto(
            result, destinationOffset = oldStringsOffset + tailBytes,
            startIndex = oldStringsOffset
        )
        ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN)
            .putInt(4, result.size).putInt(12, oldStringsOffset + tailBytes)
            .putInt(36, oldStructSize + tailBytes).putInt(structOffset + oldStructSize - 4, 4)
        return result
    }

    private fun imageWithPropertyAfterChild(): ByteArray {
        val structure = ByteBuffer.allocate(64).order(ByteOrder.BIG_ENDIAN)
        structure.putInt(1).putInt(0)
        structure.putInt(1).put("child\u0000".toByteArray())
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(2)
        structure.putInt(3).putInt(4).putInt(0).putInt(1)
        structure.putInt(2).putInt(9)
        val structureSize = structure.position()
        val strings = "reg\u0000".toByteArray()
        val structureOffset = 56
        val stringsOffset = structureOffset + structureSize
        val bytes = ByteBuffer.allocate(stringsOffset + strings.size).order(ByteOrder.BIG_ENDIAN)
        bytes.putInt(0xd00dfeed.toInt()).putInt(bytes.capacity()).putInt(structureOffset)
            .putInt(stringsOffset).putInt(40).putInt(17).putInt(16).putInt(0)
            .putInt(strings.size).putInt(structureSize)
        bytes.position(structureOffset).put(structure.array(), 0, structureSize).put(strings)
        return bytes.array()
    }

    private fun oversizedSelectedPropertyReader(): BoundedReader {
        val propertySize = 0x80000000L
        val structureOffset = 56L
        val structureSize = 8L + 12L + propertySize + 8L
        val stringsOffset = structureOffset + structureSize
        val strings = "large\u0000".toByteArray()
        val total = stringsOffset + strings.size
        val header = ByteBuffer.allocate(40).order(ByteOrder.BIG_ENDIAN)
            .putInt(0xd00dfeed.toInt()).putInt(total.toInt()).putInt(structureOffset.toInt())
            .putInt(stringsOffset.toInt()).putInt(40).putInt(17).putInt(16).putInt(0)
            .putInt(strings.size).putInt(structureSize.toInt()).array()
        val structurePrefix = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
            .putInt(1).putInt(0).putInt(3).putInt(propertySize.toInt()).putInt(0).array()
        val structureEnd = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(2).putInt(9).array()
        return object : BoundedReader {
            override val size = total
            override fun readFully(offset: Long, length: Int): ByteChunk {
                val data = ByteArray(length)
                copyOverlap(header, 0, data, offset, length)
                copyOverlap(structurePrefix, structureOffset, data, offset, length)
                copyOverlap(structureEnd, structureOffset + 20 + propertySize, data, offset, length)
                copyOverlap(strings, stringsOffset, data, offset, length)
                return ByteChunk.copyOf(ByteBuffer.wrap(data).asReadOnlyBuffer())
            }

            private fun copyOverlap(
                source: ByteArray, sourceOffset: Long,
                destination: ByteArray, readOffset: Long, readLength: Int
            ) {
                val start = maxOf(sourceOffset, readOffset)
                val end = minOf(sourceOffset + source.size, readOffset + readLength)
                if (start < end) source.copyInto(
                    destination, (start - readOffset).toInt(),
                    (start - sourceOffset).toInt(), (end - sourceOffset).toInt()
                )
            }
        }
    }

    @Test
    fun exactPropertyRetainsPathBytesAndOffset() {
        val tree = parse(image())
        assertEquals(listOf("/", "/memory@0"), tree.nodePaths)
        assertEquals("/memory@0", tree.properties.single().path)
        assertEquals("reg", tree.properties.single().name)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), tree.properties.single().bytes)
        assertEquals(92L, tree.properties.single().offset)
    }

    @Test
    fun duplicatePropertyIsCorrupt() {
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(image(duplicate = true)) }
        assertEquals("fdt.property", error.reason)
    }

    @Test
    fun exactSelectionDoesNotMaterializeUnrequestedProperty() {
        val tree = parse(image(), setOf("/" to "compatible"))
        assertEquals(listOf("/", "/memory@0"), tree.nodePaths)
        assertEquals(emptyList<FdtParser.Property>(), tree.properties)
    }

    @Test
    fun emptyRegWithUnsignedU32CellCountHasNoTuple() {
        val visitor = RecordingScanVisitor()
        scan(imageWithReg(0xffff_ffffL, 1, byteArrayOf()), visitor)
        assertEquals(
            listOf(Triple("/device", "reg", 0L)),
            visitor.propertyBegins.filter { it.second == "reg" })
        assertEquals(
            emptyList<Triple<String, String, Pair<Long, ByteArray>>>(),
            visitor.propertyChunks.filter { it.second == "reg" })
        assertEquals(emptyList<Triple<Long, Long, Long>>(), visitor.tupleBegins)
        assertEquals(emptyList<Pair<Long, ByteArray>>(), visitor.tupleChunks)
        assertEquals(emptyList<Triple<String, String, Long>>(), visitor.tupleUnavailable)
    }

    @Test
    fun malformedRegKeepsRawBytesReportsOneUnavailableAndContinues() {
        val reg = byteArrayOf(1, 2, 3, 4)
        val visitor = RecordingScanVisitor()
        scan(imageWithReg(2, 1, reg), visitor)
        assertArrayEquals(reg, visitor.propertyChunks.single { it.second == "reg" }.third.second)
        assertEquals(
            listOf(
                Triple(
                    "/device", "fdt.reg.tuple",
                    visitor.propertyValueOffsets.getValue("/device" to "reg")
                )
            ), visitor.tupleUnavailable
        )
        assertEquals(emptyList<Triple<Long, Long, Long>>(), visitor.tupleBegins)
        assertEquals(listOf("/", "/device", "/later"), visitor.nodePaths)
    }

    @Test
    fun zeroStrideRegIsLocalAndMalformedCellDeclarationIsLocal() {
        val zeroStride = RecordingScanVisitor()
        scan(imageWithReg(0, 0, byteArrayOf(7, 8, 9, 10)), zeroStride)
        assertEquals("fdt.reg.zero_stride", zeroStride.tupleUnavailable.single().second)
        assertEquals(listOf("/", "/device", "/later"), zeroStride.nodePaths)

        val badCells = RecordingScanVisitor()
        scan(imageWithReg(1, 1, byteArrayOf(1, 2, 3, 4), invalidAddressCells = true), badCells)
        assertEquals("fdt.cells.encoding", badCells.tupleUnavailable.single().second)
        assertEquals(listOf("/", "/device", "/later"), badCells.nodePaths)
    }

    @Test
    fun emptyRegSkipsZeroStrideAndMalformedCellChecks() {
        val zeroStride = RecordingScanVisitor()
        scan(imageWithReg(0, 0, byteArrayOf()), zeroStride)
        assertEquals(emptyList<Triple<String, String, Long>>(), zeroStride.tupleUnavailable)
        val badCells = RecordingScanVisitor()
        scan(imageWithReg(1, 1, byteArrayOf(), invalidAddressCells = true), badCells)
        assertEquals(emptyList<Triple<String, String, Long>>(), badCells.tupleUnavailable)
        assertEquals(listOf("/", "/device", "/later"), badCells.nodePaths)
    }

    @Test
    fun scanEmitsPropertyAndTupleChunksAtTheirExactOffsets() {
        val reg = byteArrayOf(0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 3)
        val visitor = RecordingScanVisitor()
        scan(imageWithReg(1, 2, reg), visitor)
        assertEquals(
            listOf(Triple("/device", "reg", reg.size.toLong())),
            visitor.propertyBegins.filter { it.second == "reg" })
        val propertyChunk = visitor.propertyChunks.single { it.second == "reg" }.third
        assertEquals(0L, propertyChunk.first)
        assertArrayEquals(reg, propertyChunk.second)
        assertEquals(
            listOf(
                Triple(
                    0L, reg.size.toLong(),
                    visitor.propertyValueOffsets.getValue("/device" to "reg")
                )
            ), visitor.tupleBegins
        )
        assertEquals(listOf(0L), visitor.tupleChunks.map { it.first })
        assertArrayEquals(reg, visitor.tupleChunks.single().second)
    }

    @Test
    fun overlappingStructureAndStringsAreCorrupt() {
        val bytes = image()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(12, 56)
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(bytes) }
        assertEquals("fdt.header", error.reason)
    }

    @Test
    fun structureAndStringsCannotOverlapFortyByteHeader() {
        val bytes = image()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(8, 36)
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(bytes) }
        assertEquals("fdt.header", error.reason)
        val stringsOverlap = image()
        ByteBuffer.wrap(stringsOverlap).order(ByteOrder.BIG_ENDIAN).putInt(12, 39)
        assertEquals("fdt.header", assertThrows(FdtParser.Malformed::class.java) {
            parse(stringsOverlap)
        }.reason)
    }

    @Test
    fun missingReserveMapTerminatorIsCorrupt() {
        val bytes = image()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putLong(40, 1).putLong(48, 2)
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(bytes) }
        assertEquals("fdt.reserve", error.reason)
    }

    @Test
    fun tokenReadCannotCrossDeclaredStructureEnd() {
        val bytes = imageWithShortTokenTail(2)
        val structStart = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getInt(8).toLong()
        val structEnd = structStart + ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getInt(36)
        val reader = object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                if (offset < structEnd && offset + length > structEnd)
                    throw AssertionError("read crossed structure block")
                return ByteChunk.copyOf(
                    ByteBuffer.wrap(bytes, offset.toInt(), length)
                        .slice().asReadOnlyBuffer()
                )
            }
        }
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(reader) }
        assertEquals("fdt.token", error.reason)
    }

    @Test
    fun propertyAfterChildIsCorrupt() {
        val error = assertThrows(FdtParser.Malformed::class.java) { parse(imageWithPropertyAfterChild()) }
        assertEquals("fdt.property.order", error.reason)
    }

    @Test
    fun selectedPropertyBeyondByteArrayCapacityIsResourceFailure() {
        val error = assertThrows(FdtParser.OutputCapacity::class.java) {
            parse(oversizedSelectedPropertyReader(), setOf("/" to "large"))
        }
        assertEquals("resource.output_capacity", error.reason)
    }

    @Test
    fun compatibleRequiresNonemptyTerminatedUtf8Items() {
        assertEquals(
            listOf("vendor,board", "vendor,soc"),
            FdtValues.compatible("vendor,board\u0000vendor,soc\u0000".toByteArray())
        )
        assertEquals("fdt.compatible.termination", assertThrows(FdtParser.Malformed::class.java) {
            FdtValues.compatible("vendor,board".toByteArray())
        }.reason)
        assertEquals("fdt.compatible.empty", assertThrows(FdtParser.Malformed::class.java) {
            FdtValues.compatible(byteArrayOf(0))
        }.reason)
        assertEquals("fdt.compatible.encoding", assertThrows(FdtParser.Malformed::class.java) {
            FdtValues.compatible(byteArrayOf(0xc3.toByte(), 0))
        }.reason)
    }

    @Test
    fun regUsesDirectParentAndDoesNotInheritGrandparentCells() {
        val tree = FdtParser.Tree(
            listOf(
                FdtParser.Property("/", "#address-cells", byteArrayOf(0, 0, 0, 1), 0),
                FdtParser.Property(
                    "/bus/device", "reg", byteArrayOf(
                        0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 3
                    ), 0
                )
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/bus", 0), FdtParser.Node("/bus/device", 0)), 0
        )
        assertEquals(listOf(FdtValues.Range(0x100000002L, 3)), FdtValues.ranges(tree, "/bus/device"))
    }

    @Test
    fun cellDefaultsAndTupleOrderArePreserved() {
        val tree = FdtParser.Tree(
            listOf(
                FdtParser.Property(
                    "/memory", "reg", byteArrayOf(
                        0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 2,
                        0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 4
                    ), 0
                )
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        assertEquals(
            listOf(FdtValues.Range(1, 2), FdtValues.Range(3, 4)),
            FdtValues.ranges(tree, "/memory")
        )
    }

    @Test
    fun oversizedCellWidthIsUnsupportedWhileBadTupleAndOverflowAreInvalid() {
        val tooWide = FdtParser.Tree(
            listOf(
                FdtParser.Property("/", "#address-cells", byteArrayOf(0, 0, 0, 3), 0),
                FdtParser.Property("/memory", "reg", ByteArray(20), 0)
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        assertEquals("fdt.cells.unrepresentable", assertThrows(FdtValues.Unrepresentable::class.java) {
            FdtValues.ranges(tooWide, "/memory")
        }.reason)
        val wideSize = FdtParser.Tree(
            listOf(
                FdtParser.Property("/", "#size-cells", byteArrayOf(0, 0, 0, 3), 0),
                FdtParser.Property("/memory", "reg", ByteArray(16), 0)
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        assertEquals("fdt.cells.unrepresentable", assertThrows(FdtValues.Unrepresentable::class.java) {
            FdtValues.ranges(wideSize, "/memory")
        }.reason)
        val badTuple = FdtParser.Tree(
            listOf(FdtParser.Property("/memory", "reg", ByteArray(11), 0)),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        assertEquals("fdt.reg.tuple", assertThrows(FdtParser.Malformed::class.java) {
            FdtValues.ranges(badTuple, "/memory")
        }.reason)
        val overflow = FdtParser.Tree(
            listOf(
                FdtParser.Property("/", "#address-cells", byteArrayOf(0, 0, 0, 2), 0),
                FdtParser.Property(
                    "/memory", "reg", byteArrayOf(
                        -1, -1, -1, -1, -1, -1, -1, -1, 0, 0, 0, 1
                    ), 0
                )
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        assertEquals("fdt.reg.overflow", assertThrows(FdtParser.Malformed::class.java) {
            FdtValues.ranges(overflow, "/memory")
        }.reason)
    }

    @Test
    fun memoryAndReservedSelectorsRequireTheSpecifiedNodeShapeAndStaticReg() {
        val tree = FdtParser.Tree(
            listOf(
                FdtParser.Property("/memory@0", "device_type", "memory\u0000".toByteArray(), 0),
                FdtParser.Property("/memory@0", "reg", ByteArray(12), 0),
                FdtParser.Property("/memory-no-unit", "device_type", "memory\u0000".toByteArray(), 0),
                FdtParser.Property("/memory-no-unit", "reg", ByteArray(12), 0),
                FdtParser.Property("/memory@bad", "device_type", "other\u0000".toByteArray(), 0),
                FdtParser.Property("/memory@bad", "reg", ByteArray(12), 0),
                FdtParser.Property("/soc/memory@nested", "device_type", "memory\u0000".toByteArray(), 0),
                FdtParser.Property("/soc/memory@nested", "reg", ByteArray(12), 0),
                FdtParser.Property("/reserved-memory/static@0", "reg", ByteArray(12), 0),
                FdtParser.Property("/reserved-memory/dynamic@0", "size", ByteArray(4), 0)
            ),
            listOf(
                FdtParser.Node("/", 0), FdtParser.Node("/memory@0", 0),
                FdtParser.Node("/memory-no-unit", 0), FdtParser.Node("/memory@bad", 0),
                FdtParser.Node("/soc", 0), FdtParser.Node("/soc/memory@nested", 0),
                FdtParser.Node("/reserved-memory", 0), FdtParser.Node("/reserved-memory/static@0", 0),
                FdtParser.Node("/reserved-memory/dynamic@0", 0)
            ), 0
        )
        assertEquals(listOf("/memory@0"), FdtValues.memoryNodes(tree).map { it.path })
        assertEquals(
            listOf("/reserved-memory/static@0"),
            FdtValues.reservedMemoryNodes(tree).map { it.path })
    }

    private data class ReadRange(val offset: Long, val length: Int)

    private fun tracedFdt(
        reserveOffset: Int = 40, terminateNodeName: Boolean = true,
        terminatePropertyName: Boolean = true
    ): Pair<BoundedReader, MutableList<ReadRange>> {
        val structure = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        structure.putInt(1).put(if (terminateNodeName) 0 else 0x41)
        while (structure.position() % 4 != 0) structure.put(0)
        structure.putInt(3).putInt(4).putInt(0).put(byteArrayOf(0x11, 0x22, 0x33, 0x44))
        structure.putInt(2).putInt(9)
        val strings = if (terminatePropertyName) byteArrayOf(0x70, 0x00) else byteArrayOf(0x70, 0x71)
        val structOffset = 56
        val stringsOffset = structOffset + structure.position()
        val size = stringsOffset + strings.size
        val bytes = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        bytes.putInt(0xd00dfeed.toInt()).putInt(size).putInt(structOffset).putInt(stringsOffset)
            .putInt(reserveOffset).putInt(17).putInt(16).putInt(0).putInt(strings.size)
            .putInt(structure.position())
        bytes.position(40).putLong(0).putLong(0)
        bytes.position(structOffset).put(structure.array(), 0, structure.position()).put(strings)
        val raw = bytes.array()
        val reads = mutableListOf<ReadRange>()
        return object : BoundedReader {
            override val size: Long = raw.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                reads += ReadRange(offset, length)
                return ByteChunk.copyOf(
                    ByteBuffer.wrap(raw, offset.toInt(), length)
                        .slice().asReadOnlyBuffer()
                )
            }
        } to reads
    }

    @Test
    fun preparationValidatorSkipsPropertyValuesAndBoundsEachNameBlock() {
        val (reader, reads) = tracedFdt()
        assertEquals(true, FdtStructureValidator.isValid(reader, OperationCheckpoint()))
        val propertyStart = 76L
        assertEquals(false, reads.any { it.offset < propertyStart + 4 && propertyStart < it.offset + it.length })

        val nodeBytes = ByteBuffer.allocate(64).order(ByteOrder.BIG_ENDIAN)
            .putInt(0xd00dfeed.toInt()).putInt(64).putInt(56).putInt(64).putInt(40)
            .putInt(17).putInt(16).putInt(0).putInt(0).putInt(8)
            .putLong(0).putLong(0).putInt(1).putInt(0x41414141)
            .array()
        val nodeReads = mutableListOf<ReadRange>()
        val badNode = object : BoundedReader {
            override val size: Long = nodeBytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                nodeReads += ReadRange(offset, length)
                return ByteChunk.copyOf(
                    ByteBuffer.wrap(nodeBytes, offset.toInt(), length)
                        .slice().asReadOnlyBuffer()
                )
            }
        }
        assertEquals(false, FdtStructureValidator.isValid(badNode, OperationCheckpoint()))
        assertEquals(false, nodeReads.any { it.offset < 64L && 64L < it.offset + it.length })

        val (badProperty, propertyReads) = tracedFdt(terminatePropertyName = false)
        assertEquals(false, FdtStructureValidator.isValid(badProperty, OperationCheckpoint()))
        val stringsEnd = badProperty.size
        assertEquals(false, propertyReads.any { it.offset < stringsEnd && stringsEnd < it.offset + it.length })
    }

    @Test
    fun preparationValidatorRejectsReserveRecordOverlapBeforeReadingIt() {
        val (reader, reads) = tracedFdt(reserveOffset = 56)
        assertEquals(false, FdtStructureValidator.isValid(reader, OperationCheckpoint()))
        assertEquals(false, reads.any { it.offset < 72 && 56 < it.offset + it.length })
    }

    @Test
    fun reserveOverlapPreReadGuardIsPreparationOnlyAndLegacyRetainsReadFault() {
        val raw = tracedFdt(reserveOffset = 56).first
        val prepReads = mutableListOf<ReadRange>()
        val preparationReader = object : BoundedReader {
            override val size = raw.size
            override fun readFully(offset: Long, length: Int): ByteChunk {
                prepReads += ReadRange(offset, length)
                if (offset <= 56 && 56 < offset + length) throw java.io.IOException("reserve read")
                return raw.readFully(offset, length)
            }
        }
        assertEquals(false, FdtStructureValidator.isValid(preparationReader, OperationCheckpoint()))
        assertEquals(false, prepReads.any { it.offset <= 56 && 56 < it.offset + it.length })

        val legacyReads = mutableListOf<ReadRange>()
        val legacyReader = object : BoundedReader {
            override val size = raw.size
            override fun readFully(offset: Long, length: Int): ByteChunk {
                legacyReads += ReadRange(offset, length)
                if (offset <= 56 && 56 < offset + length) throw java.io.IOException("legacy reserve read")
                return raw.readFully(offset, length)
            }
        }
        assertThrows(java.io.IOException::class.java) { parse(legacyReader) }
        assertEquals(true, legacyReads.any { it.offset <= 56 && 56 < it.offset + it.length })
    }

    @Test
    fun preparationAcceptsSparsePropertyBeyondIntCapacityWithoutReadingValue() {
        val sparse = oversizedSelectedPropertyReader()
        val valueOffset = 56L + 8L + 12L
        val valueEnd = valueOffset + 0x80000000L
        val reads = mutableListOf<ReadRange>()
        val traced = object : BoundedReader {
            override val size = sparse.size
            override fun readFully(offset: Long, length: Int): ByteChunk {
                reads += ReadRange(offset, length)
                return sparse.readFully(offset, length)
            }
        }
        assertEquals(true, FdtStructureValidator.isValid(traced, OperationCheckpoint()))
        assertEquals(false, reads.any { it.offset < valueEnd && valueOffset < it.offset + it.length })
        val legacyError = assertThrows(FdtParser.OutputCapacity::class.java) {
            parse(traced, setOf("/" to "large"))
        }
        assertEquals("resource.output_capacity", legacyError.reason)
    }

    @Test
    fun sizeCellsZeroDoesNotCreateAPhysicalRange() {
        val tree = FdtParser.Tree(
            listOf(
                FdtParser.Property("/", "#size-cells", byteArrayOf(0, 0, 0, 0), 0),
                FdtParser.Property("/memory", "reg", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 2), 0)
            ),
            listOf(FdtParser.Node("/", 0), FdtParser.Node("/memory", 0)), 0
        )
        val error = assertThrows(FdtValues.Unrepresentable::class.java) {
            FdtValues.ranges(tree, "/memory")
        }
        assertEquals("fdt.size_cells_zero_no_range", error.reason)
    }
}
