package io.github.nickji2019.kernelsymbolextractor

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.EmbeddedKallsymsTable
import io.github.nickji2019.kernelsymbolextractor.api.resource.IomemText
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolProblem
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PreparedIntrospectionResourcesTest {
    @Test fun preparedKallsymsChildReusesItsImageOccurrenceAndDoesNotBecomeBtfInput() {
        val bytes = imageWithKallsymsAndBtf()
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val prepared = KernelResources.prepare(KernelSource.arm64Image(source(bytes, opens, closes)))
        assertTrue(prepared is PreparationOutcome.Ready, prepared.toString())
        val owner = (prepared as PreparationOutcome.Ready).resources()
        val image = owner.resources().filterIsInstance<Arm64Image>().single()
        val table = owner.resources().filterIsInstance<EmbeddedKallsymsTable>().single()
        assertSame(image, table.image())
        assertEquals(3, table.symbolCount())
        assertTrue(table.regions().size > 1)
        val btf = FactQuery.typeSize("int", ProviderKind.BTF)
        assertFalse(KernelExtractors.btf().supports(btf, table))
        val symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        var retained: CombinedFactReport? = null
        try {
            val btfReport = completed(KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(btf), owner.resources()))
            assertTrue(btfReport.result(btf).usable(), btfReport.result(btf).toString())
            assertEquals(4, btfReport.result(btf).candidates().single().value().value().toBits())
            assertEquals(1, btfReport.attempts().size)
            for (selection in listOf(listOf(image, table), listOf(image), listOf(table))) {
                val report = completed(KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(symbol), selection))
                val result = report.result(symbol)
                assertTrue(result.usable(), result.toString())
                assertEquals(0x1800, result.candidates().single().value().value().toBits())
                assertEquals(1, result.candidates().single().evidence().size)
                assertEquals(1, result.attempts().size)
                retained = report
            }
            assertEquals(1, opens.get())
            assertEquals(0, closes.get(), "analyzePrepared only borrows the caller's owner")
        } finally { owner.close() }
        assertEquals(1, closes.get())
        assertEquals(0x1800, retained!!.result(symbol).candidates().single().value().value().toBits())
    }

    @Test fun physicallyIndependentTablesParticipateWithoutParentChildAmplification() {
        for (secondAddress in listOf(0x1800L, 0x1810L)) {
            val bytes = imageWithKallsymsAndBtf(8192)
            val second = imageWithKallsymsAndBtf(8192, secondAddress)
            second.copyInto(bytes, 4096 + 64, 64, 1500)
            val closes = AtomicInteger()
            val prepared = KernelResources.prepare(KernelSource.arm64Image(source(bytes, AtomicInteger(), closes)))
            assertTrue(prepared is PreparationOutcome.Ready, prepared.toString())
            val owner = (prepared as PreparationOutcome.Ready).resources()
            try {
                val parent = owner.resources().filterIsInstance<Arm64Image>().single()
                val tables = owner.resources().filterIsInstance<EmbeddedKallsymsTable>()
                assertEquals(2, tables.size)
                val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
                // Selecting the parent still includes its other occurrence when one child is also selected.
                val report = completed(KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), listOf(parent, tables.first())))
                val result = report.result(query)
                assertTrue(result.complete(), result.toString())
                if (secondAddress == 0x1800L) {
                    assertTrue(result.usable(), result.toString())
                    assertEquals(1, result.candidates().size)
                    assertEquals(2, result.candidates().single().evidence().size)
                    assertEquals(VerificationLevel.SINGLE_SOURCE, result.candidates().single().evidenceLevel())
                } else {
                    assertEquals(FactState.CONFLICT, result.state())
                    assertEquals(2, result.candidates().size)
                    assertFalse(result.usable())
                }
                assertEquals(2, result.attempts().size)
                assertEquals(0, closes.get())
            } finally { owner.close() }
            assertEquals(1, closes.get())
        }
    }

    @Test fun iomemIsAReadOnlyTextResourceWithoutImplicitKernelLoadSemantics() {
        val text = "00001000-00001fff : System RAM\n  00001200-000012ff : Kernel code\n".toByteArray()
        val closes = AtomicInteger()
        val prepared = KernelResources.prepare(KernelSource.iomem(source(text, AtomicInteger(), closes)))
        assertTrue(prepared is PreparationOutcome.Ready)
        val owner = (prepared as PreparationOutcome.Ready).resources()
        try {
            val resource = owner.resources().single() as IomemText
            assertEquals(DetectedFormat.IOMEM_TEXT, resource.origin().format())
            val copy = ByteArray(text.size)
            resource.readFully(0, text.size).asReadOnlyBuffer().get(copy)
            assertArrayEquals(text, copy)
            assertEquals(0, closes.get())
        } finally { owner.close() }
        assertEquals(1, closes.get())
    }

    @Test fun locatorLimitRetainsItsLibraryReasonInsteadOfBlamingTheSourceContract() {
        val reader = object : BoundedReader {
            override val size = 4096L
            override fun readFully(offset: Long, length: Int): ByteChunk =
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
        }
        val index = EmbeddedKallsymsParser.locate(EmbeddedImage(reader, 4096, 4096,
            Endianness.LITTLE, DetectedFormat.ARM64_IMAGE, emptyList()), SourceKind.ARM64_IMAGE, OperationCheckpoint())
        assertEquals(SourceState.LIMIT_EXCEEDED, index.data.state)
        assertEquals("symbol.scan_limit", index.data.reason)
        assertNull(index.located)
    }

    private fun completed(outcome: ExtractionOutcome<CombinedFactReport>): CombinedFactReport {
        assertTrue(outcome is ExtractionOutcome.Completed, outcome.toString())
        return (outcome as ExtractionOutcome.Completed).report()
    }
    private fun source(bytes: ByteArray, opens: AtomicInteger, closes: AtomicInteger) = ArtifactSource {
        opens.incrementAndGet()
        object : ArtifactSource.ReadLease {
            override fun size() = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
            override fun close() { closes.incrementAndGet() }
        }
    }
    private fun imageWithKallsymsAndBtf(size: Int = 4096, initTask: Long = 0x1800): ByteArray {
        val bytes = ByteArray(size)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, bytes.size.toLong())
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, 3)
        var cursor = 72
        for (name in listOf("T_text", "Dinit_task", "T_end")) {
            bytes[cursor++] = name.length.toByte()
            name.toByteArray().copyInto(bytes, cursor)
            cursor += name.length
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0)
        val tokenAt = (markerAt + 4 + 7) and -8
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in offsets.indices) {
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in offsets.indices) buffer.putShort(indexAt + index * 2, offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        longArrayOf(0x1000, initTask, 0x1000 + size.toLong()).forEachIndexed { index, address -> buffer.putLong(addressAt + index * 8, address) }
        val strings = byteArrayOf(0, 'i'.code.toByte(), 'n'.code.toByte(), 't'.code.toByte(), 0)
        buffer.position(2048)
        buffer.putShort(0xeb9f.toShort()).put(1.toByte()).put(0.toByte())
        buffer.putInt(24).putInt(0).putInt(16).putInt(16).putInt(strings.size)
        buffer.putInt(1).putInt(1 shl 24).putInt(4).putInt(32).put(strings)
        return bytes
    }
}
