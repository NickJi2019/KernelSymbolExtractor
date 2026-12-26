package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.input.DirectResourceFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class DeviceTreeContainerParserTest {
    private fun reader(bytes: ByteArray): BoundedReader = object : BoundedReader {
        override val size: Long get() = bytes.size.toLong()
        override fun readFully(offset: Long, length: Int): ByteChunk {
            require(offset >= 0 && length > 0 && offset <= bytes.size - length)
            return ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
        }
    }

    private data class ReadRange(val offset: Long, val length: Int)

    private fun tracedReader(bytes: ByteArray, reads: MutableList<ReadRange>): BoundedReader = object : BoundedReader {
        override val size: Long get() = bytes.size.toLong()
        override fun readFully(offset: Long, length: Int): ByteChunk {
            reads += ReadRange(offset, length)
            require(offset >= 0 && length > 0 && offset <= bytes.size - length)
            return ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
        }
    }

    private fun locateBoth(bytes: ByteArray): Pair<ElfFdtLocator.Image, ElfFdtLocator.Image> {
        val root = reader(bytes)
        val legacy = ElfFdtLocator(root, OperationCheckpoint()).locate()
        val preparation = ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
        return legacy to preparation
    }

    private fun assertBothRootFailures(bytes: ByteArray, expectedReason: String) {
        val root = reader(bytes)
        assertEquals(expectedReason, assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(root, OperationCheckpoint()).locate()
        }.reason)
        assertEquals(expectedReason, assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
        }.reason)
    }

    private fun artifactSource(
        bytes: ByteArray, closes: java.util.concurrent.atomic.AtomicInteger,
        failClose: Boolean = false, interruptOnClose: Boolean = false
    ) = ArtifactSource {
        object : ArtifactSource.ReadLease {
            override fun size(): Long = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                require(offset >= 0 && length > 0 && offset <= bytes.size - length)
                return ByteChunk.copyOf(
                    ByteBuffer.wrap(bytes, offset.toInt(), length)
                        .slice().asReadOnlyBuffer()
                )
            }

            override fun close() {
                closes.incrementAndGet()
                if (interruptOnClose) Thread.currentThread().interrupt()
                if (failClose) throw java.io.IOException("injected close failure")
            }
        }
    }

    private fun fdt(): ByteArray {
        val structure = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
            .putInt(1).putInt(0).putInt(2).putInt(9).array()
        val reserveMap = ByteArray(16)
        val structOffset = 56
        val total = structOffset + structure.size
        val result = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        result.putInt(0xd00dfeed.toInt()).putInt(total).putInt(structOffset).putInt(total)
            .putInt(40).putInt(17).putInt(16).putInt(0).putInt(0).putInt(structure.size)
        result.position(40).put(reserveMap)
        result.position(structOffset).put(structure)
        return result.array()
    }

    private fun vendorBoot(
        version: Int = 3, dtb: ByteArray = fdt(), dtbSizeDelta: Int = 0,
        pageSize: Int = 4096, tableEntryCount: Int = 0
    ): ByteArray {
        val headerSize = if (version == 3) 2112 else 2128
        val ramdiskSize = 1
        val dtbOffset = align(align(headerSize, pageSize) + ramdiskSize, pageSize)
        val dtbSize = dtb.size + dtbSizeDelta
        val end = dtbOffset + dtbSize
        val tableSize = tableEntryCount * 108
        val resultSize = if (version == 4) align(align(end, pageSize) + tableSize, pageSize) else end + pageSize
        val bytes = ByteArray(resultSize)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        "VNDRBOOT".toByteArray().copyInto(bytes)
        out.putInt(8, version).putInt(12, pageSize).putInt(24, ramdiskSize)
            .putInt(2096, headerSize).putInt(2100, dtbSize)
        if (version == 4) out.putInt(2112, tableSize).putInt(2116, tableEntryCount)
            .putInt(2120, 108).putInt(2124, 0)
        bytes[align(headerSize, pageSize)] = 0x55
        dtb.copyInto(bytes, dtbOffset)
        return bytes
    }

    @Test
    fun vendorBootV3UsesExactlyDtbSizeAndExcludesPagePadding() {
        val one = fdt()
        val two = fdt()
        val bytes = vendorBoot(dtb = one + two)
        val image = VendorBootParser(reader(bytes), OperationCheckpoint()).parse()
        assertEquals(3, image.version)
        assertEquals(8192L, image.children.first().offset)
        assertEquals(listOf(one.size.toLong(), two.size.toLong()), image.children.map { it.size })
        assertEquals(listOf(0, 1), image.children.map { it.ordinal })

        val oversizedRegion = vendorBoot(dtb = one, dtbSizeDelta = 1)
        assertEquals("vendor_boot.dtb_child", assertThrows(ContainerMalformed::class.java) {
            VendorBootParser(reader(oversizedRegion), OperationCheckpoint()).parse()
        }.reason)
    }

    @Test
    fun vendorBootV4ValidatesHeaderAndRamdiskTableTail() {
        val image = VendorBootParser(reader(vendorBoot(version = 4)), OperationCheckpoint()).parse()
        assertEquals(4, image.version)
        assertEquals(1, image.children.size)

        assertEquals("vendor_boot.version", assertThrows(ContainerMalformed::class.java) {
            VendorBootParser(reader(vendorBoot(version = 5)), OperationCheckpoint()).parse()
        }.reason)
        val badHeader = vendorBoot(version = 4).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(2096, 2112)
        }
        assertEquals("vendor_boot.header", assertThrows(ContainerMalformed::class.java) {
            VendorBootParser(reader(badHeader), OperationCheckpoint()).parse()
        }.reason)

        // The declared 216-byte table occupies one page after the DTB, not two pages.
        val multipleEntries = vendorBoot(version = 4, tableEntryCount = 2)
        assertEquals(1, VendorBootParser(reader(multipleEntries), OperationCheckpoint()).parse().children.size)
    }

    private fun malformedFdt(): ByteArray = fdt().also {
        ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(68, 0)
    }

    @Test
    fun vendorBootDiscoveryKeepsGeometricSiblingWhenOneFdtIsMalformed() {
        val good = fdt()
        val bad = malformedFdt()
        val root = reader(vendorBoot(dtb = bad + good))
        val image = VendorBootParser(root, OperationCheckpoint()).parse()
        assertEquals(2, image.children.size)
        assertThrows(FdtParser.Malformed::class.java) {
            FdtParser(image.children[0].reader(root), OperationCheckpoint()).parse()
        }
        assertEquals(1, FdtParser(image.children[1].reader(root), OperationCheckpoint()).parse().nodePaths.size)
    }

    private data class EntrySpec(val bytes: ByteArray, val id: Int, val revision: Int, val custom: IntArray)

    private fun dtbo(entries: List<EntrySpec>, offsets: List<Int>? = null): ByteArray {
        val headerSize = 32
        val entrySize = 32
        val tableEnd = headerSize + entrySize * entries.size
        val payloadOffsets = offsets ?: entries.indices.map { tableEnd + it * 128 }
        val total = entries.indices.maxOfOrNull { payloadOffsets[it] + entries[it].bytes.size } ?: tableEnd
        val bytes = ByteArray(total)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        out.putInt(0, 0xd7b7ab1e.toInt()).putInt(4, total).putInt(8, headerSize)
            .putInt(12, entrySize).putInt(16, entries.size).putInt(20, headerSize)
            .putInt(24, 4096).putInt(28, 0)
        entries.forEachIndexed { index, entry ->
            val at = headerSize + index * entrySize
            out.putInt(at, entry.bytes.size).putInt(at + 4, payloadOffsets[index])
                .putInt(at + 8, entry.id).putInt(at + 12, entry.revision)
            entry.custom.forEachIndexed { customIndex, value -> out.putInt(at + 16 + customIndex * 4, value) }
            entry.bytes.copyInto(bytes, payloadOffsets[index])
        }
        return bytes
    }

    @Test
    fun dtboVersionZeroPreservesEntryMetadataAndPayloadCoordinates() {
        val entries = listOf(
            EntrySpec(fdt(), 0x1234, 7, intArrayOf(1, 2, 3, 4)),
            EntrySpec(fdt(), 0x5678, 9, intArrayOf(5, 6, 7, 8)),
        )
        val image = DtboTableParser(reader(dtbo(entries)), OperationCheckpoint()).parse()
        assertEquals(2, image.entries.size)
        assertEquals(0x1234L, image.entries[0].id)
        assertEquals(7L, image.entries[0].revision)
        assertEquals(listOf(1L, 2L, 3L, 4L), image.entries[0].custom)
        assertEquals(96L, image.entries[0].offset)
        assertEquals(fdt().size.toLong(), image.entries[1].size)

        val overlapping = dtbo(entries, offsets = listOf(96, 128))
        assertEquals("dtbo.payload_overlap", assertThrows(ContainerMalformed::class.java) {
            DtboTableParser(reader(overlapping), OperationCheckpoint()).parse()
        }.reason)
    }

    @Test
    fun dtboRejectsInvalidVersionAndPayloadOutsideTotalSize() {
        val valid = dtbo(listOf(EntrySpec(fdt(), 1, 2, intArrayOf(0, 0, 0, 0))))
        val badVersion = valid.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(28, 1) }
        assertEquals("dtbo.version", assertThrows(ContainerMalformed::class.java) {
            DtboTableParser(reader(badVersion), OperationCheckpoint()).parse()
        }.reason)
        val badPayload = valid.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(36, it.size - 10)
        }
        assertEquals("dtbo.payload_range", assertThrows(ContainerMalformed::class.java) {
            DtboTableParser(reader(badPayload), OperationCheckpoint()).parse()
        }.reason)
    }

    @Test
    fun dtboEntryDiscoveryDefersMalformedUnselectedFdt() {
        val good = fdt()
        val bad = malformedFdt()
        val root = reader(
            dtbo(
                listOf(
                    EntrySpec(bad, 1, 0, intArrayOf(0, 0, 0, 0)),
                    EntrySpec(good, 2, 0, intArrayOf(0, 0, 0, 0)),
                )
            )
        )
        val entries = DtboTableParser(root, OperationCheckpoint()).parse().entries
        assertEquals(2, entries.size)
        assertThrows(FdtParser.Malformed::class.java) {
            FdtParser(entries[0].reader(root), OperationCheckpoint()).parse()
        }
        assertEquals(1, FdtParser(entries[1].reader(root), OperationCheckpoint()).parse().nodePaths.size)
    }

    private fun elf64(segmentSpecs: List<Pair<Int, ByteArray>>, totalSize: Int? = null): ByteArray {
        val phoff = 64
        val phentsize = 56
        val programEnd = phoff + phentsize * segmentSpecs.size
        val size = totalSize ?: maxOf(programEnd, segmentSpecs.maxOfOrNull { it.first + it.second.size } ?: programEnd)
        val bytes = ByteArray(size)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        segmentSpecs.forEachIndexed { index, (offset, payload) ->
            payload.copyInto(bytes, offset)
        }
        // PT_LOAD may own the ELF header itself, so rewrite the identification and program table last.
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        out.putInt(20, 1).putLong(32, phoff.toLong()).putShort(52, 64.toShort())
            .putShort(54, phentsize.toShort()).putShort(56, segmentSpecs.size.toShort())
        segmentSpecs.forEachIndexed { index, (offset, payload) ->
            val at = phoff + index * phentsize
            out.putInt(at, 1).putLong(at + 8, offset.toLong())
                .putLong(at + 32, payload.size.toLong()).putLong(at + 40, payload.size.toLong())
        }
        return bytes
    }

    @Test
    fun preparationElf52ByteNoProgramHeaderDiffersFromLegacyLocator() {
        val bytes = ByteArray(52)
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = 1; bytes[5] = 1; bytes[6] = 1
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(20, 1)
            .putShort(40, 52).putShort(42, 32).putShort(44, 0)
        val root = reader(bytes)
        assertEquals(
            emptyList<FdtSpan>(), ElfFdtLocator(root, OperationCheckpoint())
                .locateForPreparation().children
        )
        assertEquals("elf_fdt.program_headers", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(root, OperationCheckpoint()).locate()
        }.reason)
    }

    @Test
    fun ownerAllocationFailuresCloseLeaseAndPreserveCleanupThenInterruptPriority() {
        val payload = fdt() + fdt()
        val sourceBytes = vendorBoot(dtb = payload)
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val lateSiblingFault = object : DirectResourceFaults {
            override fun beforeFdtResourceConstruction(index: Int) {
                if (index == 1) throw OutOfMemoryError("injected second child allocation")
            }
        }
        val lateSibling = EngineBridge.prepareResources(
            KernelSource.vendorBoot(artifactSource(sourceBytes, closes)),
            ScratchImageFaults.NONE, lateSiblingFault
        )
        val failed = org.junit.jupiter.api.Assertions.assertInstanceOf(
            PreparationOutcome.Failed::class.java, lateSibling
        )
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.allocation_failed", failed.failure().code().value())
        assertEquals(1, closes.get())

        val cleanupCloses = java.util.concurrent.atomic.AtomicInteger()
        val cleanupFailure = EngineBridge.prepareResources(
            KernelSource.vendorBoot(artifactSource(sourceBytes, cleanupCloses, failClose = true)),
            ScratchImageFaults.NONE, lateSiblingFault
        )
        val cleanup = org.junit.jupiter.api.Assertions.assertInstanceOf(
            PreparationOutcome.Failed::class.java, cleanupFailure
        )
        assertEquals(FailureStage.CLEANUP, cleanup.stage())
        assertEquals("resource.cleanup_failed", cleanup.failure().code().value())
        assertEquals(1, cleanupCloses.get())

        Thread.interrupted()
        val interruptCloses = java.util.concurrent.atomic.AtomicInteger()
        val interruptFault = object : DirectResourceFaults {
            override fun beforeReadyOutcomeConstruction() {
                throw OutOfMemoryError("injected Ready allocation")
            }
        }
        try {
            val interrupted = EngineBridge.prepareResources(
                KernelSource.vendorBoot(
                    artifactSource(
                        sourceBytes, interruptCloses,
                        interruptOnClose = true
                    )
                ), ScratchImageFaults.NONE, interruptFault
            )
            val cancelled = org.junit.jupiter.api.Assertions.assertInstanceOf(
                PreparationOutcome.Cancelled::class.java, interrupted
            )
            assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason())
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, interruptCloses.get())
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun elfFindsOnlyCompleteFdtInsidePtLoadAndHandlesBlockBoundary() {
        val tree = fdt()
        val start = 65_532
        val payload = ByteArray(start + tree.size).also { tree.copyInto(it, start) }
        val bytes = elf64(listOf(0 to payload), totalSize = payload.size)
        val expected = listOf(FdtSpan(start.toLong(), tree.size.toLong(), 0))
        val (legacy, preparation) = locateBoth(bytes)
        assertEquals(expected, legacy.children)
        assertEquals(expected, preparation.children)
        assertEquals(listOf(ElfFdtLocator.Segment(0, payload.size.toLong())), legacy.segments)
        assertEquals(legacy.segments, preparation.segments)
        assertEquals(tree.size.toLong(), preparation.children.single().reader(reader(bytes)).size)
    }

    @Test
    fun elfDoesNotJoinSegmentsOrScanUnownedBytesAndRejectsOverlappingLoadOwnership() {
        val tree = fdt()
        val bytes = elf64(listOf(256 to tree.copyOfRange(0, 36), 512 to tree.copyOfRange(36, tree.size)))
        val (splitLegacy, splitPreparation) = locateBoth(bytes)
        assertEquals(emptyList<FdtSpan>(), splitLegacy.children)
        assertEquals(emptyList<FdtSpan>(), splitPreparation.children)

        val unowned = ByteArray(512)
        tree.copyInto(unowned, 256)
        val unownedBytes = elf64(emptyList(), 512).also {
            unowned.copyInto(it, 0)
            // Restore the valid ELF header and leave the FDT outside every PT_LOAD.
            byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(it)
            it[4] = 2; it[5] = 1; it[6] = 1
            val header = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(20, 1).putLong(32, 64).putShort(52, 64.toShort())
                .putShort(54, 56.toShort()).putShort(56, 0)
        }
        val (unownedLegacy, unownedPreparation) = locateBoth(unownedBytes)
        assertEquals(emptyList<FdtSpan>(), unownedLegacy.children)
        assertEquals(emptyList<FdtSpan>(), unownedPreparation.children)

        val overlapping = elf64(listOf(256 to ByteArray(128), 320 to ByteArray(128)))
        assertEquals("elf_fdt.ambiguous_file_ownership", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(reader(overlapping), OperationCheckpoint()).locate()
        }.reason)
        assertEquals("elf_fdt.ambiguous_file_ownership", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(reader(overlapping), OperationCheckpoint()).locateForPreparation()
        }.reason)
    }

    @Test
    fun elfIgnoresMalformedMagicCandidates() {
        val badFdt = fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(4, 1) }
        val (legacy, preparation) = locateBoth(elf64(listOf(256 to badFdt)))
        assertEquals(emptyList<FdtSpan>(), legacy.children)
        assertEquals(emptyList<FdtSpan>(), preparation.children)

        val good = fdt()
        val badToken = fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(56, 0xfeed) }
        val badVersion = fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(20, 16) }
        val candidates = elf64(listOf(256 to badToken, 512 to good, 768 to badVersion, 1024 to good))
        val (candidateLegacy, candidatePreparation) = locateBoth(candidates)
        val expected = listOf(FdtSpan(512, good.size.toLong(), 0), FdtSpan(1024, good.size.toLong(), 1))
        assertEquals(expected, candidateLegacy.children)
        assertEquals(expected, candidatePreparation.children)
    }

    @Test
    fun elf32ProgramHeadersUseTheirClassSpecificLayout() {
        val tree = fdt()
        val phoff = 52
        val payloadOffset = 84
        val bytes = ByteArray(payloadOffset + tree.size)
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = 1
        bytes[5] = 1
        bytes[6] = 1
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(16, 3.toShort()).putShort(18, 183.toShort()).putInt(20, 1).putInt(28, phoff)
            .putShort(40, 52.toShort()).putShort(42, 32.toShort()).putShort(44, 1.toShort())
        out.putInt(phoff, 1).putInt(phoff + 4, payloadOffset).putInt(phoff + 16, tree.size)
            .putInt(phoff + 20, tree.size)
        tree.copyInto(bytes, payloadOffset)

        val expected = listOf(FdtSpan(payloadOffset.toLong(), tree.size.toLong(), 0))
        val (legacy, preparation) = locateBoth(bytes)
        assertEquals(1, legacy.elfClass)
        assertEquals(1, preparation.elfClass)
        assertEquals(expected, legacy.children)
        assertEquals(expected, preparation.children)
    }

    private fun elfExtendedProgramCount(elfClass: Int, actualCount: Long = 65_535): ByteArray {
        val headerSize = if (elfClass == 1) 52 else 64
        val programEntrySize = if (elfClass == 1) 32 else 56
        val sectionEntrySize = if (elfClass == 1) 40 else 64
        val programOffset = headerSize
        val sectionOffset = programOffset + 65_535 * programEntrySize
        val payloadOffset = sectionOffset + sectionEntrySize
        val tree = fdt()
        val bytes = ByteArray(payloadOffset + tree.size)
        val order = ByteOrder.LITTLE_ENDIAN
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = elfClass.toByte()
        bytes[5] = 1
        bytes[6] = 1
        val out = ByteBuffer.wrap(bytes).order(order)
        out.putInt(20, 1)
        if (elfClass == 1) {
            out.putInt(28, programOffset).putInt(32, sectionOffset)
                .putShort(40, headerSize.toShort()).putShort(42, programEntrySize.toShort())
                .putShort(44, 0xffff.toShort()).putShort(46, sectionEntrySize.toShort())
                .putShort(48, 1.toShort())
            out.putInt(sectionOffset + 28, actualCount.toInt())
            val lastProgram = programOffset + (65_535 - 1) * programEntrySize
            out.putInt(lastProgram, 1).putInt(lastProgram + 4, payloadOffset)
                .putInt(lastProgram + 16, tree.size).putInt(lastProgram + 20, tree.size)
        } else {
            out.putLong(32, programOffset.toLong()).putLong(40, sectionOffset.toLong())
                .putShort(52, headerSize.toShort()).putShort(54, programEntrySize.toShort())
                .putShort(56, 0xffff.toShort()).putShort(58, sectionEntrySize.toShort())
                .putShort(60, 1.toShort())
            out.putInt(sectionOffset + 44, actualCount.toInt())
            val lastProgram = programOffset + (65_535 - 1) * programEntrySize
            out.putInt(lastProgram, 1).putLong(lastProgram + 8, payloadOffset.toLong())
                .putLong(lastProgram + 32, tree.size.toLong()).putLong(lastProgram + 40, tree.size.toLong())
        }
        tree.copyInto(bytes, payloadOffset)
        return bytes
    }

    @Test
    fun elf32AndElf64ResolveExtendedProgramHeaderCountsFromSectionZero() {
        val expectedOffsets = mapOf(1 to 2_097_212L, 2 to 3_670_088L)
        for (elfClass in listOf(1, 2)) {
            val fixture = elfExtendedProgramCount(elfClass)
            val (legacy, preparation) = locateBoth(fixture)
            val expected = listOf(FdtSpan(expectedOffsets.getValue(elfClass), fdt().size.toLong(), 0))
            assertEquals(elfClass, legacy.elfClass)
            assertEquals(elfClass, preparation.elfClass)
            assertEquals(expected, legacy.children)
            assertEquals(expected, preparation.children)
            assertEquals(legacy.segments, preparation.segments)
        }
    }

    @Test
    fun elfExtendedProgramCountRejectsMissingSectionZeroAndInvalidCount() {
        val valid = elfExtendedProgramCount(2)
        val missingSectionZero = valid.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(40, 0)
        }
        assertBothRootFailures(missingSectionZero, "elf_fdt.extended_program_count")

        val tooSmallCount = elfExtendedProgramCount(2, actualCount = 1)
        assertBothRootFailures(tooSmallCount, "elf_fdt.extended_program_count")

        val sectionOffset = 64 + 65_535 * 56
        val truncatedSectionZero = valid.copyOf(sectionOffset + 63)
        assertBothRootFailures(truncatedSectionZero, "elf_fdt.extended_program_count")
    }

    private fun fdtWithProperty(value: ByteArray): Pair<ByteArray, Long> {
        val struct = ByteBuffer.allocate(20 + align(value.size, 4) + 8).order(ByteOrder.BIG_ENDIAN)
        struct.putInt(1).putInt(0) // empty-name root
        struct.putInt(3).putInt(value.size).putInt(0)
        val valueOffset = 56L + struct.position()
        struct.put(value)
        while (struct.position() % 4 != 0) struct.put(0)
        struct.putInt(2).putInt(9)
        val structureSize = struct.position()
        val strings = byteArrayOf(0x70, 0x72, 0x6f, 0x70, 0x00) // prop\0
        val stringsOffset = 56 + structureSize
        val total = stringsOffset + strings.size
        val bytes = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        bytes.putInt(0xd00dfeed.toInt()).putInt(total).putInt(56).putInt(stringsOffset)
            .putInt(40).putInt(17).putInt(16).putInt(0).putInt(strings.size).putInt(structureSize)
        bytes.position(40).putLong(0).putLong(0)
        bytes.position(56).put(struct.array(), 0, structureSize).put(strings)
        return bytes.array() to valueOffset
    }

    @Test
    fun preparationOuterMagicScanIsSeparateAndNeverReadsPropertyValueOutsideScanWindow() {
        val noMagicReads = mutableListOf<ReadRange>()
        val missingMagic = elf64(emptyList(), 128)
        val badMagic = missingMagic.copyOf().also { it[0] = 0 }
        assertEquals("input.format_unsupported", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(tracedReader(badMagic, noMagicReads), OperationCheckpoint()).locateForPreparation()
        }.reason)
        assertEquals(listOf(ReadRange(0, 4)), noMagicReads)

        val (payload, valueOffset) = fdtWithProperty(ByteArray(128) { 0x5a })
        val rootOffset = 256
        val bytes = elf64(listOf(rootOffset to payload))
        val reads = mutableListOf<ReadRange>()
        val image = ElfFdtLocator(tracedReader(bytes, reads), OperationCheckpoint()).locateForPreparation()
        assertEquals(listOf(FdtSpan(rootOffset.toLong(), payload.size.toLong(), 0)), image.children)
        assertEquals(listOf(ReadRange(0, 4), ReadRange(0, 16), ReadRange(0, 64)), reads.take(3))
        val propertyStart = rootOffset + valueOffset
        val propertyEnd = propertyStart + 128
        val valueOverlaps = reads.filter { it.offset < propertyEnd && propertyStart < it.offset + it.length }
        assertEquals(
            listOf(ReadRange(rootOffset.toLong(), payload.size)), valueOverlaps,
            "only the documented outer PT_LOAD scan window may overlap property value bytes"
        )
    }

    @Test
    fun nestedFdtInsidePropertyValueHasSameOverlapTerminalForBothLocators() {
        val nested = fdt()
        val (outer, _) = fdtWithProperty(nested)
        val bytes = elf64(listOf(256 to outer))
        val root = reader(bytes)
        assertEquals("elf_fdt.overlapping_candidates", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(root, OperationCheckpoint()).locate()
        }.reason)
        assertEquals("elf_fdt.overlapping_candidates", assertThrows(ContainerMalformed::class.java) {
            ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
        }.reason)
    }

    private fun align(value: Int, alignment: Int): Int = (value + alignment - 1) / alignment * alignment
}
