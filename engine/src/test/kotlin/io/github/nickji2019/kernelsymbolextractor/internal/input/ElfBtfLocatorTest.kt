package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class ElfBtfLocatorTest {
    private val names = byteArrayOf(0) + ".shstrtab\u0000.BTF\u0000.BTF_ids\u0000".toByteArray()
    private val limits = StandardLimits.btf

    private fun elf(btf: ByteArray = TestFixtures.btf(), order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        count: Int = 4, nameIndex: Int = 1, duplicate: Boolean = false): ByteArray {
        val tableEnd = 64 + count * 64
        val btfOffset = tableEnd + 192
        val bytes = ByteArray(btfOffset + btf.size)
        val header = ByteBuffer.wrap(bytes).order(order)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = if (order == ByteOrder.LITTLE_ENDIAN) 1 else 2
        bytes[6] = 1
        header.putShort(16, 3.toShort()).putShort(18, 183.toShort()).putInt(20, 1)
            .putLong(40, 64L).putShort(52, 64.toShort()).putShort(58, 64.toShort())
            .putShort(60, count.toShort())
            .putShort(62, nameIndex.toShort())
        fun section(index: Int, name: Int, type: Int, flags: Long, offset: Long, length: Long) {
            val at = 64 + index * 64
            header.putInt(at, name).putInt(at + 4, type).putLong(at + 8, flags)
                .putLong(at + 24, offset).putLong(at + 32, length)
        }
        section(nameIndex, 1, 3, 0, tableEnd.toLong(), names.size.toLong())
        section(2, 11, 1, 2, btfOffset.toLong(), btf.size.toLong())
        section(3, 16, 1, 0, 0, 0)
        if (duplicate) section(4, 11, 1, 0, btfOffset.toLong(), btf.size.toLong())
        names.copyInto(bytes, tableEnd)
        btf.copyInto(bytes, btfOffset)
        return bytes
    }

    private fun edit(bytes: ByteArray, order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        block: (ByteBuffer) -> Unit): ByteArray = bytes.copyOf().also {
        block(ByteBuffer.wrap(it).order(order))
    }

    private fun convert(bytes: ByteArray, target: BtfTarget = BtfTarget.AARCH64_LE,
        kind: SourceKind = SourceKind.ELF_VMLINUX): BtfMaterial =
        assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            ExtractionCoordinator.convert(TestFixtures.source(bytes), kind, target, limits)).material()

    private fun virtualSource(bytes: ByteArray, size: Long, closes: AtomicInteger = AtomicInteger()): ArtifactSource =
        ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val output = ByteArray(length)
                    for (index in output.indices) {
                        val position = offset + index
                        if (position < bytes.size) output[index] = bytes[position.toInt()]
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(output).asReadOnlyBuffer())
                }
                override fun close() { closes.incrementAndGet() }
            }
        }

    @Test fun elfRouteReturnsOwnedBtfAndDirectReport() {
        val btf = TestFixtures.btf()
        val bytes = elf(btf)
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val extractor = EngineBridge
        val material = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            extractor.convertBtf(TestFixtures.source(bytes, opens, closes), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE))
            .material()
        assertEquals(SourceKind.ELF_VMLINUX, material.sourceKind())
        assertEquals(DetectedFormat.ELF, material.detectedFormat())
        assertEquals(SourceState.READY, material.state())
        assertEquals(btf.size, material.data()!!.size())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        val step = material.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
        assertEquals(UInt64.fromBits(512), step.inputOffset())
        assertEquals(UInt64.fromBits(btf.size.toLong()), step.inputLength())
        assertEquals(DetectedFormat.RAW_BTF, step.outputFormat())
        val report = assertInstanceOf(ExtractionOutcome.Completed::class.java,
            extractor.extractBtf(TestFixtures.memberRequest(), listOf(material))).report() as BtfReport
        val value = report.facts()["task_struct.cred"]!!.resolution() as FactResolution.Value
        assertEquals(UInt64.fromBits(4), (value.value() as FactValue.OffsetValue).value())
        assertEquals(SourceKind.ELF_VMLINUX, report.providers().single().sources().single().sourceKind())
        assertEquals(1, opens.get())
    }

    @Test fun bigEndianAndExecutableAreAcceptedButWrongTargetIsNot() {
        val big = elf(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN), ByteOrder.BIG_ENDIAN)
        assertEquals(SourceState.READY, convert(big, BtfTarget.AARCH64_BE).state())
        assertEquals(SourceState.TARGET_MISMATCH, convert(big).state())
        val executable = edit(elf()) { it.putShort(16, 2.toShort()) }
        assertEquals(SourceState.READY, convert(executable).state())
        val btfWrongEndian = elf(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN))
        assertEquals(SourceState.BTF_CORRUPT, convert(btfWrongEndian).state())
    }

    @Test fun absentDuplicateAndWrongRouteStayDistinct() {
        assertEquals(SourceState.BTF_ABSENT, convert(edit(elf()) { it.putInt(192, 16) }).state())
        assertEquals(SourceState.BTF_AMBIGUOUS, convert(elf(count = 5, duplicate = true)).state())
        val noSections = edit(elf()) {
            it.putLong(40, 0L).putShort(60, 0.toShort()).putShort(62, 0.toShort())
        }
        assertEquals(SourceState.BTF_ABSENT, convert(noSections).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(TestFixtures.btf()).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED,
            convert(elf(), kind = SourceKind.RAW_BTF).state())
    }

    @Test fun malformedHeadersAndSentinelsAreSourceCorrupt() {
        assertEquals(SourceState.SOURCE_CORRUPT, convert(elf().copyOf(40)).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putShort(52, 32.toShort()) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putLong(40, Long.MAX_VALUE) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putInt(68, 1) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) {
            it.putLong(40, 0L).putShort(60, 0.toShort()).putShort(62, 1.toShort())
        }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putLong(224, Long.MAX_VALUE) }).state())
    }

    @Test fun unsupportedElfAndSectionFeaturesAreTyped() {
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.put(4, 1.toByte()) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.put(5, 3.toByte()) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putShort(18, 62.toShort()) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(20, 2) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(48, 1) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putShort(58, 32.toShort()) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putShort(62, 0.toShort()) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putLong(136, 0x800L) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putLong(200, 0x800L) }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(196, 8) }).state())
    }

    @Test fun nameTableBoundariesAndBtfHeaderFailuresAreTyped() {
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.put(320, 1.toByte()) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.put(344, 1.toByte()) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putInt(192, 1000) }).state())
        assertEquals(SourceState.BTF_CORRUPT, convert(edit(elf()) { it.put(512, 1.toByte()) }).state())
        assertEquals(SourceState.BTF_CORRUPT, convert(edit(elf()) { it.putLong(224, 0L) }).state())
        val emptyNames = edit(elf()) {
            it.putLong(160, 0L).putInt(128, 0).putInt(192, 0).putInt(256, 0)
        }
        assertEquals(SourceState.BTF_ABSENT, convert(emptyNames).state())
        assertEquals(SourceState.SOURCE_CORRUPT,
            convert(edit(emptyNames) { it.putInt(192, 11) }).state())
    }

    @Test fun extendedCountAndNameIndexAreAcceptedWithinTheCap() {
        val bytes = elf(count = 65_536, nameIndex = 65_535)
        val extended = edit(bytes) {
            it.putShort(60, 0.toShort()).putShort(62, 0xffff.toShort())
            it.putLong(96, 65_536L).putInt(104, 65_535)
        }
        assertEquals(SourceState.READY, convert(extended).state())
        assertEquals(SourceState.SOURCE_CORRUPT,
            convert(edit(extended) { it.putLong(96, 57L) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT,
            convert(edit(extended) { it.putInt(104, 57) }).state())
    }

    @Test fun sectionAndNameCapsRejectBeforeLargeBtfCopy() {
        val base = elf()
        val tooMany = edit(base) { it.putShort(60, 0.toShort()).putLong(96, 65_537L) }
        assertEquals(SourceState.LIMIT_EXCEEDED,
            (ExtractionCoordinator.convert(virtualSource(tooMany, 5_000_000L),
                SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                as BtfConversionOutcome.Completed).material().state())
        val btfAtMax = edit(base) { it.putLong(224, BtfData.MAX_BYTES.toLong()) }
        val declared = 512L + BtfData.MAX_BYTES
        val within = (ExtractionCoordinator.convert(virtualSource(btfAtMax, declared),
            SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
            as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READY, within.state())
        assertEquals(UInt64.fromBits(BtfData.MAX_BYTES.toLong()),
            within.conversionSteps().single().inputLength())
        val tooLarge = edit(base) { it.putLong(224, BtfData.MAX_BYTES.toLong() + 1) }
        assertEquals(SourceState.LIMIT_EXCEEDED,
            (ExtractionCoordinator.convert(virtualSource(tooLarge, declared + 1),
                SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                as BtfConversionOutcome.Completed).material().state())
        val namesAtMax = edit(base) { it.putLong(160, 1_048_576L) }
        val nameSourceSize = 320L + 1_048_576L
        assertEquals(SourceState.READY,
            (ExtractionCoordinator.convert(virtualSource(namesAtMax, nameSourceSize),
                SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                as BtfConversionOutcome.Completed).material().state())
        val namesTooLarge = edit(base) { it.putLong(160, 1_048_577L) }
        assertEquals(SourceState.LIMIT_EXCEEDED,
            (ExtractionCoordinator.convert(virtualSource(namesTooLarge, nameSourceSize + 1),
                SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                as BtfConversionOutcome.Completed).material().state())
    }

    @Test fun readFailureKeepsElfFormatAndCloseFailureDiscardsMaterial() {
        val bytes = elf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (reads.incrementAndGet() == 3) throw IOException("read failed")
                    return ByteChunk.copyOf(ByteBuffer.wrap(
                        bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer())
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        val result = ExtractionCoordinator.convert(source, SourceKind.ELF_VMLINUX,
            BtfTarget.AARCH64_LE, limits) as BtfConversionOutcome.Completed
        assertEquals(SourceState.READ_FAILED, result.material().state())
        assertEquals(DetectedFormat.ELF, result.material().detectedFormat())
        assertEquals(UInt64.fromBits(bytes.size.toLong()), result.material().sourceByteCount())
        assertTrue(result.material().conversionSteps().isEmpty())
        assertEquals(1, closes.get())
        val badClose = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(ByteBuffer.wrap(
                    bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer())
                override fun close() { throw IOException("close failed") }
            }
        }
        assertEquals(FailureStage.CLEANUP,
            (ExtractionCoordinator.convert(badClose, SourceKind.ELF_VMLINUX,
                BtfTarget.AARCH64_LE, limits) as BtfConversionOutcome.Failed).stage())
    }

    @Test fun interruptCancelsBeforeOpeningOrDuringReadAndClosesLease() {
        val bytes = elf()
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val source = TestFixtures.source(bytes, opens, closes)
        try {
            Thread.currentThread().interrupt()
            assertEquals(BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                ExtractionCoordinator.convert(source, SourceKind.ELF_VMLINUX,
                    BtfTarget.AARCH64_LE, limits))
            assertEquals(0, opens.get())
        } finally {
            Thread.interrupted()
        }
        val interrupted = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    Thread.currentThread().interrupt()
                    throw IOException("interrupted")
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        try {
            assertEquals(BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                ExtractionCoordinator.convert(interrupted, SourceKind.ELF_VMLINUX,
                    BtfTarget.AARCH64_LE, limits))
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, closes.get())
        } finally {
            Thread.interrupted()
        }
    }
}
