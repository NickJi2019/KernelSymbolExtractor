/*
 * Tests vendor boot, DTBO, and ELF containers for FDT discovery, validation, and ownership.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.input.DirectResourceFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks FDT container locators and preparation behavior across supported container formats. */
internal class DeviceTreeContainerParserTest {
    /** Creates a bounded reader over in-memory bytes. */
    private fun reader(bytes: ByteArray): BoundedReader =
        object : BoundedReader {
            override val size: Long
                get() = bytes.size.toLong()

            /** Reads a requested range from the test reader. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                require(offset >= 0 && length > 0 && offset <= bytes.size - length)
                return ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
            }
        }

    /** Records a source read range for assertions. */
    private data class ReadRange(val offset: Long, val length: Int)

    /** Creates a reader that records every requested range. */
    private fun tracedReader(bytes: ByteArray, reads: MutableList<ReadRange>): BoundedReader =
        object : BoundedReader {
            override val size: Long
                get() = bytes.size.toLong()

            /** Reads a range and appends it to the read trace. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += ReadRange(offset, length)
                require(offset >= 0 && length > 0 && offset <= bytes.size - length)
                return ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
            }
        }

    /** Locates both preparation and legacy views in the supplied bytes. */
    private fun locateBoth(bytes: ByteArray): Pair<ElfFdtLocator.Image, ElfFdtLocator.Image> {
        val root = reader(bytes)
        val legacy = ElfFdtLocator(root, OperationCheckpoint()).locate()
        val preparation = ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
        return legacy to preparation
    }

    /** Checks that both locators return the expected root failure for malformed bytes. */
    private fun assertBothRootFailures(bytes: ByteArray, expectedReason: String) {
        val root = reader(bytes)
        assertEquals(
            expectedReason,
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(root, OperationCheckpoint()).locate()
                }
                .reason)
        assertEquals(
            expectedReason,
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
                }
                .reason)
    }

    /** Creates a fault-injecting artifact source with a close counter. */
    private fun artifactSource(
        bytes: ByteArray,
        closes: java.util.concurrent.atomic.AtomicInteger,
        failClose: Boolean = false,
        interruptOnClose: Boolean = false,
        failReadAt: Long = -1
    ) = ArtifactSource {
        object : ArtifactSource.ReadLease {
            /** Returns the artifact source size. */
            override fun size(): Long = bytes.size.toLong()

            /** Reads a requested artifact range. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                if (offset == failReadAt) throw java.io.IOException("injected child failure")
                require(offset >= 0 && length > 0 && offset <= bytes.size - length)
                return ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
            }

            /** Closes the artifact source, optionally failing during cleanup. */
            override fun close() {
                closes.incrementAndGet()
                if (interruptOnClose) Thread.currentThread().interrupt()
                if (failClose) throw java.io.IOException("injected close failure")
            }
        }
    }

    /** Builds a valid FDT byte fixture. */
    private fun fdt(): ByteArray {
        val structure =
            ByteBuffer.allocate(16)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(1)
                .putInt(0)
                .putInt(2)
                .putInt(9)
                .array()
        val reserveMap = ByteArray(16)
        val structOffset = 56
        val total = structOffset + structure.size
        val result = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        result
            .putInt(0xd00dfeed.toInt())
            .putInt(total)
            .putInt(structOffset)
            .putInt(total)
            .putInt(40)
            .putInt(17)
            .putInt(16)
            .putInt(0)
            .putInt(0)
            .putInt(structure.size)
        result.position(40).put(reserveMap)
        result.position(structOffset).put(structure)
        return result.array()
    }

    /** Builds a vendor boot image fixture for the requested version. */
    private fun vendorBoot(
        version: Int = 3,
        dtb: ByteArray = fdt(),
        dtbSizeDelta: Int = 0,
        pageSize: Int = 4096,
        tableEntryCount: Int = 0
    ): ByteArray {
        val headerSize = if (version == 3) 2112 else 2128
        val ramdiskSize = 1
        val dtbOffset = align(align(headerSize, pageSize) + ramdiskSize, pageSize)
        val dtbSize = dtb.size + dtbSizeDelta
        val end = dtbOffset + dtbSize
        val tableSize = tableEntryCount * 108
        val resultSize =
            if (version == 4) align(align(end, pageSize) + tableSize, pageSize) else end + pageSize
        val bytes = ByteArray(resultSize)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        "VNDRBOOT".toByteArray().copyInto(bytes)
        out.putInt(8, version)
            .putInt(12, pageSize)
            .putInt(24, ramdiskSize)
            .putInt(2096, headerSize)
            .putInt(2100, dtbSize)
        if (version == 4)
            out.putInt(2112, tableSize)
                .putInt(2116, tableEntryCount)
                .putInt(2120, 108)
                .putInt(2124, 0)
        bytes[align(headerSize, pageSize)] = 0x55
        dtb.copyInto(bytes, dtbOffset)
        return bytes
    }

    /** Verifies vendor boot v3 uses exactly the declared DTB size and excludes page padding. */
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
        assertEquals(
            "vendor_boot.dtb_child",
            assertThrows(ContainerMalformed::class.java) {
                    VendorBootParser(reader(oversizedRegion), OperationCheckpoint()).parse()
                }
                .reason)
    }

    /** Verifies vendor boot v4 validates its header and ramdisk table tail. */
    @Test
    fun vendorBootV4ValidatesHeaderAndRamdiskTableTail() {
        val image = VendorBootParser(reader(vendorBoot(version = 4)), OperationCheckpoint()).parse()
        assertEquals(4, image.version)
        assertEquals(1, image.children.size)

        assertEquals(
            "vendor_boot.version",
            assertThrows(ContainerMalformed::class.java) {
                    VendorBootParser(reader(vendorBoot(version = 5)), OperationCheckpoint()).parse()
                }
                .reason)
        val badHeader =
            vendorBoot(version = 4).also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(2096, 2112)
            }
        assertEquals(
            "vendor_boot.header",
            assertThrows(ContainerMalformed::class.java) {
                    VendorBootParser(reader(badHeader), OperationCheckpoint()).parse()
                }
                .reason)

        // The declared 216-byte table occupies one page after the DTB, not two pages.
        val multipleEntries = vendorBoot(version = 4, tableEntryCount = 2)
        assertEquals(
            1,
            VendorBootParser(reader(multipleEntries), OperationCheckpoint()).parse().children.size)
    }

    /** Builds a malformed FDT fixture. */
    private fun malformedFdt(): ByteArray =
        fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(68, 0) }

    /**
     * Verifies vendor boot discovery preserves a geometric sibling when another FDT is malformed.
     */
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
        assertEquals(
            1,
            FdtParser(image.children[1].reader(root), OperationCheckpoint()).parse().nodePaths.size)
    }

    /** Describes a DTBO entry's payload and metadata fields. */
    private data class EntrySpec(
        val bytes: ByteArray,
        val id: Int,
        val revision: Int,
        val custom: IntArray
    )

    /** Builds a DTBO image from entry fixtures and optional offsets. */
    private fun dtbo(entries: List<EntrySpec>, offsets: List<Int>? = null): ByteArray {
        val headerSize = 32
        val entrySize = 32
        val tableEnd = headerSize + entrySize * entries.size
        val payloadOffsets = offsets ?: entries.indices.map { tableEnd + it * 128 }
        val total =
            entries.indices.maxOfOrNull { payloadOffsets[it] + entries[it].bytes.size } ?: tableEnd
        val bytes = ByteArray(total)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        out.putInt(0, 0xd7b7ab1e.toInt())
            .putInt(4, total)
            .putInt(8, headerSize)
            .putInt(12, entrySize)
            .putInt(16, entries.size)
            .putInt(20, headerSize)
            .putInt(24, 4096)
            .putInt(28, 0)
        entries.forEachIndexed { index, entry ->
            val at = headerSize + index * entrySize
            out.putInt(at, entry.bytes.size)
                .putInt(at + 4, payloadOffsets[index])
                .putInt(at + 8, entry.id)
                .putInt(at + 12, entry.revision)
            entry.custom.forEachIndexed { customIndex, value ->
                out.putInt(at + 16 + customIndex * 4, value)
            }
            entry.bytes.copyInto(bytes, payloadOffsets[index])
        }
        return bytes
    }

    /** Verifies DTBO v0 preserves entry metadata and payload coordinates. */
    @Test
    fun dtboVersionZeroPreservesEntryMetadataAndPayloadCoordinates() {
        val entries =
            listOf(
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
        assertEquals(
            "dtbo.payload_overlap",
            assertThrows(ContainerMalformed::class.java) {
                    DtboTableParser(reader(overlapping), OperationCheckpoint()).parse()
                }
                .reason)
    }

    /** Verifies DTBO rejects invalid versions and payloads outside the declared total size. */
    @Test
    fun dtboRejectsInvalidVersionAndPayloadOutsideTotalSize() {
        val valid = dtbo(listOf(EntrySpec(fdt(), 1, 2, intArrayOf(0, 0, 0, 0))))
        val badVersion =
            valid.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(28, 1) }
        assertEquals(
            "dtbo.version",
            assertThrows(ContainerMalformed::class.java) {
                    DtboTableParser(reader(badVersion), OperationCheckpoint()).parse()
                }
                .reason)
        val badPayload =
            valid.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(36, it.size - 10)
            }
        assertEquals(
            "dtbo.payload_range",
            assertThrows(ContainerMalformed::class.java) {
                    DtboTableParser(reader(badPayload), OperationCheckpoint()).parse()
                }
                .reason)
    }

    /** Verifies entry discovery defers malformed FDT validation until an entry is selected. */
    @Test
    fun dtboEntryDiscoveryDefersMalformedUnselectedFdt() {
        val good = fdt()
        val bad = malformedFdt()
        val root =
            reader(
                dtbo(
                    listOf(
                        EntrySpec(bad, 1, 0, intArrayOf(0, 0, 0, 0)),
                        EntrySpec(good, 2, 0, intArrayOf(0, 0, 0, 0)),
                    )))
        val entries = DtboTableParser(root, OperationCheckpoint()).parse().entries
        assertEquals(2, entries.size)
        assertThrows(FdtParser.Malformed::class.java) {
            FdtParser(entries[0].reader(root), OperationCheckpoint()).parse()
        }
        assertEquals(
            1, FdtParser(entries[1].reader(root), OperationCheckpoint()).parse().nodePaths.size)
    }

    /** Builds an ELF64 fixture from load-segment payloads and an optional total size. */
    private fun elf64(segmentSpecs: List<Pair<Int, ByteArray>>, totalSize: Int? = null): ByteArray {
        val phoff = 64
        val phentsize = 56
        val programEnd = phoff + phentsize * segmentSpecs.size
        val size =
            totalSize
                ?: maxOf(
                    programEnd,
                    segmentSpecs.maxOfOrNull { it.first + it.second.size } ?: programEnd)
        val bytes = ByteArray(size)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        segmentSpecs.forEachIndexed { index, (offset, payload) -> payload.copyInto(bytes, offset) }
        // PT_LOAD may own the ELF header itself, so rewrite the identification and program table
        // last.
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        out.putInt(20, 1)
            .putLong(32, phoff.toLong())
            .putShort(52, 64.toShort())
            .putShort(54, phentsize.toShort())
            .putShort(56, segmentSpecs.size.toShort())
        segmentSpecs.forEachIndexed { index, (offset, payload) ->
            val at = phoff + index * phentsize
            out.putInt(at, 1)
                .putLong(at + 8, offset.toLong())
                .putLong(at + 32, payload.size.toLong())
                .putLong(at + 40, payload.size.toLong())
        }
        return bytes
    }

    /**
     * Verifies preparation's 52-byte no-program-header ELF differs from the legacy locator result.
     */
    @Test
    fun preparationElf52ByteNoProgramHeaderDiffersFromLegacyLocator() {
        val bytes = ByteArray(52)
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(bytes)
        bytes[4] = 1
        bytes[5] = 1
        bytes[6] = 1
        ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(20, 1)
            .putShort(40, 52)
            .putShort(42, 32)
            .putShort(44, 0)
        val root = reader(bytes)
        assertEquals(
            emptyList<FdtSpan>(),
            ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation().children)
        assertEquals(
            "elf_fdt.program_headers",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(root, OperationCheckpoint()).locate()
                }
                .reason)
    }

    /**
     * Verifies owner-allocation failures close leases and preserve cleanup-over-interrupt priority.
     */
    @Test
    fun ownerAllocationFailuresCloseLeaseAndPreserveCleanupThenInterruptPriority() {
        val payload = fdt() + fdt()
        val sourceBytes = vendorBoot(dtb = payload)
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val lateSiblingFault =
            object : DirectResourceFaults {
                /** Injects failure before constructing an FDT resource at the specified index. */
                override fun beforeFdtResourceConstruction(index: Int) {
                    if (index == 1) throw OutOfMemoryError("injected second child allocation")
                }
            }
        val lateSibling =
            EngineBridge.prepareResources(
                TestSources.vendorBoot(artifactSource(sourceBytes, closes)),
                ScratchImageFaults.NONE,
                lateSiblingFault)
        val failed =
            org.junit.jupiter.api.Assertions.assertInstanceOf(
                PreparationOutcome.Failed::class.java, lateSibling)
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.allocation_failed", failed.failure().code().value())
        assertEquals(1, closes.get())

        val cleanupCloses = java.util.concurrent.atomic.AtomicInteger()
        val cleanupFailure =
            EngineBridge.prepareResources(
                TestSources.vendorBoot(
                    artifactSource(sourceBytes, cleanupCloses, failClose = true)),
                ScratchImageFaults.NONE,
                lateSiblingFault)
        val cleanup =
            org.junit.jupiter.api.Assertions.assertInstanceOf(
                PreparationOutcome.Failed::class.java, cleanupFailure)
        assertEquals(FailureStage.CLEANUP, cleanup.stage())
        assertEquals("resource.cleanup_failed", cleanup.failure().code().value())
        assertEquals(1, cleanupCloses.get())

        Thread.interrupted()
        val interruptCloses = java.util.concurrent.atomic.AtomicInteger()
        val interruptFault =
            object : DirectResourceFaults {
                /** Injects failure before constructing the ready preparation outcome. */
                override fun beforeReadyOutcomeConstruction() {
                    throw OutOfMemoryError("injected Ready allocation")
                }
            }
        try {
            val interrupted =
                EngineBridge.prepareResources(
                    TestSources.vendorBoot(
                        artifactSource(sourceBytes, interruptCloses, interruptOnClose = true)),
                    ScratchImageFaults.NONE,
                    interruptFault)
            val cancelled =
                org.junit.jupiter.api.Assertions.assertInstanceOf(
                    PreparationOutcome.Cancelled::class.java, interrupted)
            assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason())
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, interruptCloses.get())
        } finally {
            Thread.interrupted()
        }
    }

    /**
     * Verifies ELF discovery finds complete FDTs inside PT_LOAD segments across block boundaries.
     */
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

    /**
     * Verifies ELF discovery does not join segments or scan unowned bytes and rejects overlapping
     * load ownership.
     */
    @Test
    fun elfDoesNotJoinSegmentsOrScanUnownedBytesAndRejectsOverlappingLoadOwnership() {
        val tree = fdt()
        val bytes =
            elf64(listOf(256 to tree.copyOfRange(0, 36), 512 to tree.copyOfRange(36, tree.size)))
        val (splitLegacy, splitPreparation) = locateBoth(bytes)
        assertEquals(emptyList<FdtSpan>(), splitLegacy.children)
        assertEquals(emptyList<FdtSpan>(), splitPreparation.children)

        val unowned = ByteArray(512)
        tree.copyInto(unowned, 256)
        val unownedBytes =
            elf64(emptyList(), 512).also {
                unowned.copyInto(it, 0)
                // Restore the valid ELF header and leave the FDT outside every PT_LOAD.
                byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(it)
                it[4] = 2
                it[5] = 1
                it[6] = 1
                val header = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                header
                    .putInt(20, 1)
                    .putLong(32, 64)
                    .putShort(52, 64.toShort())
                    .putShort(54, 56.toShort())
                    .putShort(56, 0)
            }
        val (unownedLegacy, unownedPreparation) = locateBoth(unownedBytes)
        assertEquals(emptyList<FdtSpan>(), unownedLegacy.children)
        assertEquals(emptyList<FdtSpan>(), unownedPreparation.children)

        val overlapping = elf64(listOf(256 to ByteArray(128), 320 to ByteArray(128)))
        assertEquals(
            "elf_fdt.ambiguous_file_ownership",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(reader(overlapping), OperationCheckpoint()).locate()
                }
                .reason)
        assertEquals(
            "elf_fdt.ambiguous_file_ownership",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(reader(overlapping), OperationCheckpoint()).locateForPreparation()
                }
                .reason)
    }

    /** Verifies malformed FDT magic candidates are ignored during ELF discovery. */
    @Test
    fun elfIgnoresMalformedMagicCandidates() {
        val badFdt = fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(4, 1) }
        val (legacy, preparation) = locateBoth(elf64(listOf(256 to badFdt)))
        assertEquals(emptyList<FdtSpan>(), legacy.children)
        assertEquals(emptyList<FdtSpan>(), preparation.children)

        val good = fdt()
        val badToken =
            fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(56, 0xfeed) }
        val badVersion =
            fdt().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(20, 16) }
        val candidates =
            elf64(listOf(256 to badToken, 512 to good, 768 to badVersion, 1024 to good))
        val (candidateLegacy, candidatePreparation) = locateBoth(candidates)
        val expected =
            listOf(FdtSpan(512, good.size.toLong(), 0), FdtSpan(1024, good.size.toLong(), 1))
        assertEquals(expected, candidateLegacy.children)
        assertEquals(expected, candidatePreparation.children)
    }

    /** Verifies ELF32 program headers use their class-specific layout. */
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
        out.putShort(16, 3.toShort())
            .putShort(18, 183.toShort())
            .putInt(20, 1)
            .putInt(28, phoff)
            .putShort(40, 52.toShort())
            .putShort(42, 32.toShort())
            .putShort(44, 1.toShort())
        out.putInt(phoff, 1)
            .putInt(phoff + 4, payloadOffset)
            .putInt(phoff + 16, tree.size)
            .putInt(phoff + 20, tree.size)
        tree.copyInto(bytes, payloadOffset)

        val expected = listOf(FdtSpan(payloadOffset.toLong(), tree.size.toLong(), 0))
        val (legacy, preparation) = locateBoth(bytes)
        assertEquals(1, legacy.elfClass)
        assertEquals(1, preparation.elfClass)
        assertEquals(expected, legacy.children)
        assertEquals(expected, preparation.children)
    }

    /** Builds an ELF fixture with the requested extended program-header count. */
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
            out.putInt(28, programOffset)
                .putInt(32, sectionOffset)
                .putShort(40, headerSize.toShort())
                .putShort(42, programEntrySize.toShort())
                .putShort(44, 0xffff.toShort())
                .putShort(46, sectionEntrySize.toShort())
                .putShort(48, 1.toShort())
            out.putInt(sectionOffset + 28, actualCount.toInt())
            val lastProgram = programOffset + (65_535 - 1) * programEntrySize
            out.putInt(lastProgram, 1)
                .putInt(lastProgram + 4, payloadOffset)
                .putInt(lastProgram + 16, tree.size)
                .putInt(lastProgram + 20, tree.size)
        } else {
            out.putLong(32, programOffset.toLong())
                .putLong(40, sectionOffset.toLong())
                .putShort(52, headerSize.toShort())
                .putShort(54, programEntrySize.toShort())
                .putShort(56, 0xffff.toShort())
                .putShort(58, sectionEntrySize.toShort())
                .putShort(60, 1.toShort())
            out.putInt(sectionOffset + 44, actualCount.toInt())
            val lastProgram = programOffset + (65_535 - 1) * programEntrySize
            out.putInt(lastProgram, 1)
                .putLong(lastProgram + 8, payloadOffset.toLong())
                .putLong(lastProgram + 32, tree.size.toLong())
                .putLong(lastProgram + 40, tree.size.toLong())
        }
        tree.copyInto(bytes, payloadOffset)
        return bytes
    }

    /** Verifies ELF32 and ELF64 resolve extended program-header counts from section zero. */
    @Test
    fun elf32AndElf64ResolveExtendedProgramHeaderCountsFromSectionZero() {
        val expectedOffsets = mapOf(1 to 2_097_212L, 2 to 3_670_088L)
        for (elfClass in listOf(1, 2)) {
            val fixture = elfExtendedProgramCount(elfClass)
            val (legacy, preparation) = locateBoth(fixture)
            val expected =
                listOf(FdtSpan(expectedOffsets.getValue(elfClass), fdt().size.toLong(), 0))
            assertEquals(elfClass, legacy.elfClass)
            assertEquals(elfClass, preparation.elfClass)
            assertEquals(expected, legacy.children)
            assertEquals(expected, preparation.children)
            assertEquals(legacy.segments, preparation.segments)
        }
    }

    /** Verifies extended program counts reject a missing section zero and invalid count values. */
    @Test
    fun elfExtendedProgramCountRejectsMissingSectionZeroAndInvalidCount() {
        val valid = elfExtendedProgramCount(2)
        val missingSectionZero =
            valid.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(40, 0)
            }
        assertBothRootFailures(missingSectionZero, "elf_fdt.extended_program_count")

        val tooSmallCount = elfExtendedProgramCount(2, actualCount = 1)
        assertBothRootFailures(tooSmallCount, "elf_fdt.extended_program_count")

        val sectionOffset = 64 + 65_535 * 56
        val truncatedSectionZero = valid.copyOf(sectionOffset + 63)
        assertBothRootFailures(truncatedSectionZero, "elf_fdt.extended_program_count")
    }

    /** Builds an FDT with one property and returns its bytes and value offset. */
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
        bytes
            .putInt(0xd00dfeed.toInt())
            .putInt(total)
            .putInt(56)
            .putInt(stringsOffset)
            .putInt(40)
            .putInt(17)
            .putInt(16)
            .putInt(0)
            .putInt(strings.size)
            .putInt(structureSize)
        bytes.position(40).putLong(0).putLong(0)
        bytes.position(56).put(struct.array(), 0, structureSize).put(strings)
        return bytes.array() to valueOffset
    }

    /**
     * Verifies preparation's outer magic scan is separate and does not read property data beyond
     * its scan window.
     */
    @Test
    fun preparationOuterMagicScanIsSeparateAndNeverReadsPropertyValueOutsideScanWindow() {
        val noMagicReads = mutableListOf<ReadRange>()
        val missingMagic = elf64(emptyList(), 128)
        val badMagic = missingMagic.copyOf().also { it[0] = 0 }
        assertEquals(
            "input.format_unsupported",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(tracedReader(badMagic, noMagicReads), OperationCheckpoint())
                        .locateForPreparation()
                }
                .reason)
        assertEquals(listOf(ReadRange(0, 4)), noMagicReads)

        val (payload, valueOffset) = fdtWithProperty(ByteArray(128) { 0x5a })
        val rootOffset = 256
        val bytes = elf64(listOf(rootOffset to payload))
        val reads = mutableListOf<ReadRange>()
        val image =
            ElfFdtLocator(tracedReader(bytes, reads), OperationCheckpoint()).locateForPreparation()
        assertEquals(listOf(FdtSpan(rootOffset.toLong(), payload.size.toLong(), 0)), image.children)
        assertEquals(listOf(ReadRange(0, 4), ReadRange(0, 16), ReadRange(0, 64)), reads.take(3))
        val propertyStart = rootOffset + valueOffset
        val propertyEnd = propertyStart + 128
        val valueOverlaps =
            reads.filter { it.offset < propertyEnd && propertyStart < it.offset + it.length }
        assertEquals(
            listOf(ReadRange(rootOffset.toLong(), payload.size)),
            valueOverlaps,
            "only the documented outer PT_LOAD scan window may overlap property value bytes")
    }

    /**
     * Verifies nested FDT in a property value has the same overlap termination in both locators.
     */
    @Test
    fun nestedFdtInsidePropertyValueHasSameOverlapTerminalForBothLocators() {
        val nested = fdt()
        val (outer, _) = fdtWithProperty(nested)
        val bytes = elf64(listOf(256 to outer))
        val root = reader(bytes)
        assertEquals(
            "elf_fdt.overlapping_candidates",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(root, OperationCheckpoint()).locate()
                }
                .reason)
        assertEquals(
            "elf_fdt.overlapping_candidates",
            assertThrows(ContainerMalformed::class.java) {
                    ElfFdtLocator(root, OperationCheckpoint()).locateForPreparation()
                }
                .reason)
    }

    private fun entry(id: Int) = EntrySpec(fdt(), id, 0, IntArray(4))

    @Test
    fun onlySelectedEnvelopesAreReadAfterSharedGeometry() {
        fun classify(bytes: ByteArray, kind: SourceKind, index: Int): List<ReadRange> {
            val reads = mutableListOf<ReadRange>()
            val result = FdtResourceClassifier.classify(tracedReader(bytes, reads), kind,
                OperationCheckpoint(), FdtSelection(setOf(index), emptySet()))
            assertEquals(index, result.resources.single().childIndex)
            assertEquals(listOf(null, index), result.attempts.map { it.childIndex })
            return reads
        }
        val vendor = classify(vendorBoot(dtb = fdt() + fdt()), SourceKind.VENDOR_BOOT, 1)
        assertEquals(listOf(ReadRange(8192, 4), ReadRange(8196, 4)),
            vendor.filter { it.offset in 8192L until 8192L + fdt().size })
        assertEquals(1, vendor.count { it == ReadRange(8192L + fdt().size, 40) })
        val reverse = dtbo(listOf(entry(0), entry(1)), listOf(224, 96))
        val table = classify(reverse, SourceKind.DTBO, 1)
        assertEquals(listOf(ReadRange(96, 40)), table.filter { it.offset >= 96 })
        assertEquals(2, table.count { it.length == 32 && it.offset in listOf(32L, 64L) })
    }

    @Test
    fun selectedChildCannotHideMalformedSharedMetadataOrNestedElf() {
        fun check(bytes: ByteArray, kind: SourceKind, selection: FdtSelection) {
            val full = FdtResourceClassifier.classify(reader(bytes), kind, OperationCheckpoint())
            val partial = FdtResourceClassifier.classify(reader(bytes), kind, OperationCheckpoint(), selection)
            assertTrue(full.resources.isEmpty())
            assertEquals(full, partial)
        }
        val first = FdtSelection(setOf(0), emptySet())
        check(vendorBoot(dtb = fdt() + ByteArray(48)), SourceKind.VENDOR_BOOT, first)
        check(dtbo(listOf(entry(0), entry(1)), listOf(96, 100)), SourceKind.DTBO, first)
        val (outer, _) = fdtWithProperty(fdt())
        check(elf64(listOf(256 to outer)), SourceKind.ELF_DEVICE_TREES,
            FdtSelection(emptySet(), setOf(256L to outer.size.toLong())))
    }

    private fun query(child: DeviceTreeChild) =
        FactQuery.deviceTreeProperty(DeviceTreeView.base(child), "/", "model")

    private fun selected(root: KernelSource, vararg requests: FactQuery<*>) =
        (PreparedSelection.plan(listOf(root), AnalysisRequest.of(*requests), CodeRuleSet(emptyList()))
            .let { EngineBridge.prepareSelected(it, 0, root) } as PreparationOutcome.Ready).resources()

    @Test
    fun elfSelectionRequiresExactSpanAndExplicitPreparationKeepsAll() {
        val bytes = elf64(listOf(256 to fdt(), 512 to fdt()))
        val root = TestSources.elfWithDeviceTrees(ByteBuffer.wrap(bytes))
        val input = KernelInput.elfWithDeviceTrees(root)
        fun child(at: Long, size: Int) = query(DeviceTreeChild.elfOffset(
            input, UInt64.fromBits(at), UInt64.fromBits(size.toLong())))
        selected(root, child(512, fdt().size)).use {
            assertEquals(UInt64.fromBits(512), it.resources().single().origin().sourceOffset())
        }
        selected(root, child(512, fdt().size + 1)).use {
            assertTrue(it.resources().isEmpty())
            assertEquals(1, it.attempts().size)
        }
        (KernelResources.prepare(root) as PreparationOutcome.Ready).resources().use {
            assertEquals(2, it.resources().size)
        }
    }

    @Test
    fun hiddenPhysicalAndDirectRequestsShareOnlyTheirActualOverlayChildren() {
        val root = TestSources.dtbo(ByteBuffer.wrap(dtbo(listOf(entry(0), entry(1), entry(2)))))
        val input = KernelInput.dtbo(root)
        val base = TestSources.rawFdt(ByteBuffer.wrap(fdt()))
        val child = DeviceTreeChild.index(input, 2)
        val other = DeviceTreeChild.index(input, 0)
        val view = DeviceTreeView.overlay(DeviceTreeChild.index(KernelInput.rawFdt(base), 0),
            listOf(child, other))
        selected(root, FactQuery.kernelPhysicalLoad(view), query(child)).use { owner ->
            assertEquals(listOf(0, 2), owner.resources().map { (it as FdtBlob).childIndex().asInt })
            assertEquals(listOf(null, 0, 2), owner.attempts().map { it.childIndex() })
        }
        assertEquals(listOf(child, other), (view as DeviceTreeView.Overlay).overlays())
    }

    @Test
    fun missingOrdinalDoesNotInheritAnotherChildFailureOrRootReady() {
        val invalid = fdt().also { ByteBuffer.wrap(it).putInt(8, -1) }
        val root = TestSources.vendorBoot(ByteBuffer.wrap(vendorBoot(dtb = invalid + fdt())))
        val input = KernelInput.vendorBoot(root)
        val bad = query(DeviceTreeChild.index(input, 0))
        val absent = query(DeviceTreeChild.index(input, 3))
        val report = KernelExtractors.extract(root, bad, absent)
        assertEquals("fdt.header", report.result(bad).attempts().single().reason().value())
        assertEquals("analysis.no_input", report.result(absent).attempts().single().reason().value())
        assertEquals("fdt.header", report.sources().single().reason().value())
    }

    @Test
    fun dtboSelectedFaultFailsAndUnselectedFaultDoesNotInterruptCleanup() {
        val bytes = dtbo(listOf(entry(0), entry(1)))
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val root = TestSources.dtbo(artifactSource(bytes, closes, failReadAt = 96))
        val input = KernelInput.dtbo(root)
        fun prepare(index: Int): PreparationOutcome {
            val request = AnalysisRequest.of(query(DeviceTreeChild.index(input, index)))
            return PreparedSelection.plan(listOf(root), request, CodeRuleSet(emptyList())).let { EngineBridge.prepareSelected(it, 0, root) }
        }
        (prepare(1) as PreparationOutcome.Ready).resources().use {
            assertEquals(1, (it.resources().single() as FdtBlob).childIndex().asInt)
        }
        assertEquals(1, closes.get())
        val failure = prepare(0) as PreparationOutcome.Failed
        assertEquals(FailureStage.RESOURCE, failure.stage())
        assertEquals("resource.read_failed", failure.failure().code().value())
        assertEquals(2, closes.get())
    }

    @Test
    fun sameOrdinalsInDistinctRootsDoNotTransferSelection() {
        val bytes = dtbo(listOf(entry(0), entry(1)))
        val first = TestSources.dtbo(ByteBuffer.wrap(bytes))
        val second = TestSources.dtbo(ByteBuffer.wrap(bytes))
        val view = DeviceTreeView.overlay(DeviceTreeChild.index(KernelInput.dtbo(first), 1),
            listOf(DeviceTreeChild.index(KernelInput.dtbo(second), 0)))
        val request = AnalysisRequest.of(FactQuery.deviceTreeProperty(view, "/", "model"))
        val roots = listOf(first, second)
        val selection = PreparedSelection.plan(roots, request, CodeRuleSet(emptyList()))
        roots.forEachIndexed { i, root ->
            (EngineBridge.prepareSelected(selection, i, root) as PreparationOutcome.Ready).resources().use { owner ->
                val blob = owner.resources().single() as FdtBlob
                assertSame(root, blob.origin().root())
                assertEquals(1 - i, blob.childIndex().asInt)
            }
        }
    }

    @Test
    fun rawNonzeroOrdinalHasNoBindingEvenWithReadableRoot() {
        val root = TestSources.rawFdt(ByteBuffer.wrap(fdt()))
        val absent = query(DeviceTreeChild.index(KernelInput.rawFdt(root), 1))
        val report = KernelExtractors.extract(root, absent)
        assertEquals("analysis.no_input", report.result(absent).attempts().single().reason().value())
    }

    @Test
    fun rawNonzeroOrdinalDoesNotOpenRootOrSuppressValidZero() {
        val unavailable = TestSources.rawFdt(ArtifactSource { error("unused raw root opened") })
        val absent = query(DeviceTreeChild.index(KernelInput.rawFdt(unavailable), 1))
        val report = KernelExtractors.extract(unavailable, absent)
        assertTrue(report.sources().isEmpty())
        assertEquals("analysis.no_input", report.result(absent).attempts().single().reason().value())

        val root = TestSources.rawFdt(ByteBuffer.wrap(fdt()))
        val input = KernelInput.rawFdt(root)
        selected(root, query(DeviceTreeChild.index(input, 1)), query(DeviceTreeChild.index(input, 0))).use {
            assertEquals(0, (it.resources().single() as FdtBlob).childIndex().asInt)
        }
    }

    @Test
    fun validSiblingDoesNotEraseSelectedFailureInHighLevelReport() {
        val invalid = fdt().also { ByteBuffer.wrap(it).putInt(8, -1) }
        val root = TestSources.vendorBoot(ByteBuffer.wrap(vendorBoot(dtb = invalid + fdt())))
        val input = KernelInput.vendorBoot(root)
        val bad = query(DeviceTreeChild.index(input, 0))
        val good = query(DeviceTreeChild.index(input, 1))
        val report = KernelExtractors.extract(root, bad, good)
        assertEquals("fdt.header", report.result(bad).attempts().single().reason().value())
        assertEquals("analysis.no_input", report.result(good).attempts().single().reason().value())
        assertEquals("fdt.header", report.sources().single().reason().value())
    }

    /** Rounds a value up to the requested alignment. */
    private fun align(value: Int, alignment: Int): Int =
        (value + alignment - 1) / alignment * alignment
}
