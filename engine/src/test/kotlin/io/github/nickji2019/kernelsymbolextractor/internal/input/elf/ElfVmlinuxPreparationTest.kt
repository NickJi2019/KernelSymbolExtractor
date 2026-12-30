/*
 * Tests preparation of ELF vmlinux views, ownership, failure mapping, and section origins.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace.STATIC_VIRTUAL
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection
import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfDataRegion
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.input.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.*
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks ELF vmlinux resource preparation and retained section metadata. */
internal class ElfVmlinuxPreparationTest {
    private val size = FactQuery.typeSize("foo")
    private val symbol = FactQuery.symbol("foo", STATIC_VIRTUAL)

    @Test
    fun selectedTablesShareDirectoryAndSkipUnrelatedPayloads() {
        val bytes = tinyElf()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun offset(index: Int) = header.getLong(64 + index * 64 + 24)
        fun run(vararg queries: FactQuery<*>) {
            val calls = mutableListOf<Pair<Long, Int>>()
            val closes = AtomicInteger()
            val root = TestSources.elfVmlinux(source(bytes, AtomicInteger(), closes) { at, n ->
                calls += at to n
            })
            val report = KernelExtractors.extract(root, *queries)
            assertEquals(1, closes.get())
            assertEquals(queries.size, report.attempts().size)
            for (i in 0 until 7) assertEquals(1, calls.count { it == (64L + i * 64 to 64) })
            fun touches(index: Int) = calls.any { (at, n) ->
                at < offset(index + 1) && at + n > offset(index)
            }
            assertEquals(size in queries, touches(2))
            assertEquals(symbol in queries, touches(3))
            assertEquals(symbol in queries, touches(4))
            assertTrue(calls.none { (at, n) -> at + n > offset(5) })
        }
        run(size)
        run(symbol)
        run(size, symbol)
    }

    @Test
    fun partialFailureBelongsOnlyToItsSelectedQueries() {
        fun check(edit: (ByteBuffer) -> Unit, query: FactQuery<*>, reason: String) {
            val bytes = tinyElf()
            edit(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
            val root = TestSources.elfVmlinux(source(bytes, AtomicInteger(), AtomicInteger()))
            val report = KernelExtractors.extract(root, size, symbol)
            assertEquals(2, report.attempts().size)
            assertEquals(2, report.sources().size)
            assertEquals(1, report.sources().count { it.reason().value() == reason })
            for (q in listOf(size, symbol)) {
                val attempts = report.result(q).attempts().filterIsInstance<FactAttempt.NoInput>()
                assertEquals(if (q == query) listOf(reason) else emptyList(),
                    attempts.map { it.reason().value() }.filter { it == reason })
            }
        }
        val btf = 64 + 2 * 64
        val sym = 64 + 3 * 64
        val data = 64 + 6 * 64
        check({ it.putInt(btf, 0) }, size, "btf.no_table")
        check({ it.putInt(sym + 4, 1) }, symbol, "symbol.no_table")
        check({ it.putInt(sym + 40, 99) }, symbol, "symbol.elf_corrupt")
        check({ it.put(it.getLong(btf + 24).toInt(), 0) }, size, "btf.malformed")
        check({ it.putInt(data, it.getInt(btf)) }, size, "btf.ambiguous")
        check({ it.putInt(data + 4, 2) }, symbol, "symbol.ambiguous")
    }

    @Test
    fun brokenBtfDoesNotSuppressRealSymbolAndDuplicateSectionsKeepBothDetails() {
        val original = tinyElf()
        val bytes = original.copyOf(original.size + 48 + 5)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val btf = 64 + 2 * 64
        val sym = 64 + 3 * 64
        val strings = 64 + 4 * 64
        val data = 64 + 6 * 64
        val at = original.size
        header.putLong(sym + 24, at.toLong()).putLong(sym + 32, 48)
        header.putLong(strings + 24, at + 48L).putLong(strings + 32, 5)
        header.putInt(at + 24, 1).put(at + 28, 2).putShort(at + 30, 5).putLong(at + 32, 0x1000)
        "foo".toByteArray().copyInto(bytes, at + 49)
        header.put(header.getLong(btf + 24).toInt(), 0)
        fun root() = TestSources.elfVmlinux(source(bytes, AtomicInteger(), AtomicInteger()))
        val recovered = KernelExtractors.extract(root(), size, symbol)
        assertTrue(recovered.result(symbol).usable())
        assertEquals(1, recovered.result(symbol).candidates().single().evidence().size)
        assertEquals("btf.malformed", recovered.result(size).attempts().single().reason().value())

        header.putInt(data, header.getInt(btf))
        val input = root()
        val selection = PreparedSelection.plan(
            listOf(input), AnalysisRequest.of(size, symbol), CodeRuleSet(emptyList()))
        (EngineBridge.prepareSelected(selection, 0, input) as PreparationOutcome.Ready).resources().use { owner ->
            assertTrue(owner.resources().single() is ElfSymbolTable)
            assertEquals(listOf(2, 6), owner.attempts().filter {
                it.state() == SourceState.BTF_AMBIGUOUS
            }.map { it.childIndex() })
        }
        val ambiguous = KernelExtractors.extract(root(), size, symbol)
        assertTrue(ambiguous.result(symbol).usable())
        assertEquals("btf.ambiguous", ambiguous.result(size).attempts().single().reason().value())
        assertEquals(1, ambiguous.sources().count { it.state() == SourceState.BTF_AMBIGUOUS })
    }

    @Test
    fun sharedFailureAndTwoMissingFamiliesNeverCountReadySummary() {
        fun extract(bytes: ByteArray) = KernelExtractors.extract(
            TestSources.elfVmlinux(source(bytes, AtomicInteger(), AtomicInteger())), size, symbol)
        val invalid = extract(byteArrayOf(1, 2, 3, 4))
        assertEquals(2, invalid.sources().size)
        assertEquals(setOf(ProviderKind.BTF, ProviderKind.SYMBOL),
            invalid.attempts().map { it.kind() }.toSet())
        assertTrue(invalid.sources().all { it.reason().value() == "input.format_unsupported" })

        val bytes = tinyElf()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(40, 0).putShort(60, 0).putShort(62, 0)
        val missing = extract(bytes)
        assertEquals(listOf("btf.no_table", "symbol.no_table"),
            missing.sources().map { it.reason().value() })
        assertEquals(listOf("btf.no_table"), missing.result(size).attempts().map { it.reason().value() })
        assertEquals(listOf("symbol.no_table"), missing.result(symbol).attempts().map { it.reason().value() })
    }

    @Test
    fun selectedCompanionIoFailureIsTerminalAndUnselectedCompanionIsNeverRead() {
        val bytes = tinyElf()
        val strtab = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getLong(64 + 4 * 64 + 24)
        val closes = AtomicInteger()
        val root = TestSources.elfVmlinux(source(bytes, AtomicInteger(), closes, failOffset = strtab))
        fun prepare(vararg queries: FactQuery<*>) = PreparedSelection.plan(
            listOf(root), AnalysisRequest.of(*queries), CodeRuleSet(emptyList())).let { EngineBridge.prepareSelected(it, 0, root) }
        (prepare(size) as PreparationOutcome.Ready).resources().use { owner ->
            assertTrue(owner.resources().single() is BtfTable)
        }
        assertEquals(1, closes.get())
        val failed = prepare(size, symbol) as PreparationOutcome.Failed
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.read_failed", failed.failure().code().value())
        assertEquals(2, closes.get())
    }

    @Test
    fun symbolOnlyExcludesSymtabNamedBtfEvenWithoutTypeDemand() {
        val bytes = tinyElf()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(64 + 3 * 64, b.getInt(64 + 2 * 64))
        val root = TestSources.elfVmlinux(source(bytes, AtomicInteger(), AtomicInteger(),
            failOffset = b.getLong(64 + 3 * 64 + 24)))
        val report = KernelExtractors.extract(root, symbol)
        assertEquals("symbol.no_table", report.sources().single().reason().value())
    }

    /** Verifies open, read, and close faults follow ELF resource and cleanup contracts. */
    @Test
    fun openReadAndCloseFaultsUseElfResourceAndCleanupContracts() {
        val openFailure =
            KernelResources.prepare(
                TestSources.elfVmlinux(ArtifactSource { throw IOException("open") }))
                as PreparationOutcome.Failed
        assertEquals(FailureStage.RESOURCE, openFailure.stage())
        assertEquals("resource.open_failed", openFailure.failure().code().value())

        val data = tinyElf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val readAndCloseFailure = source(data, reads, closes, failOffset = 556, failClose = true)
        val readResult = KernelResources.prepare(TestSources.elfVmlinux(readAndCloseFailure))
        val readFailure =
            assertInstanceOf(
                PreparationOutcome.Failed::class.java,
                readResult,
                "unexpected ELF result: ${describe(readResult)}")
        assertEquals(FailureStage.CLEANUP, readFailure.stage())
        assertEquals("resource.cleanup_failed", readFailure.failure().code().value())
        assertEquals(1, closes.get())
    }

    /** Verifies interruption during directory reading closes the root and returns cancellation. */
    @Test
    fun interruptDuringDirectoryReadClosesRootAndReturnsCancelled() {
        val data = tinyElf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source =
            source(
                data,
                reads,
                closes,
                afterRead = { offset, _ -> if (offset == 64L) Thread.currentThread().interrupt() })
        try {
            val outcome = KernelResources.prepare(TestSources.elfVmlinux(source))
            assertInstanceOf(PreparationOutcome.Cancelled::class.java, outcome)
            assertEquals(1, closes.get())
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies allocation failure after partial view creation returns no owner and closes once. */
    @Test
    fun allocationFailureAfterPartialViewConstructionReturnsNoOwnerAndClosesOnce() {
        val data = tinyElf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = source(data, reads, closes)
        val callbackCount = AtomicInteger()
        val fault =
            object : DirectResourceFaults {
                /** Injects failure immediately before resource construction. */
                override fun beforeResourceConstruction() {
                    if (callbackCount.incrementAndGet() == 2) throw OutOfMemoryError("injected")
                }
            }
        val result =
            EngineBridge.prepareResources(
                TestSources.elfVmlinux(source), ScratchImageFaults.NONE, fault)
        val outcome =
            assertInstanceOf(
                PreparationOutcome.Failed::class.java,
                result,
                "unexpected ELF result: ${describe(result)}")
        assertEquals(FailureStage.RESOURCE, outcome.stage())
        assertEquals("resource.allocation_failed", outcome.failure().code().value())
        assertEquals(1, closes.get())
    }

    /**
     * Verifies a ready ELF view maps later source I/O failures to IOException and still closes
     * once.
     */
    @Test
    fun readyElfViewMapsLaterSourceIoToIOExceptionAndCloseStillClosesOnce() {
        val data = tinyElf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = source(data, reads, closes, failOffset = 622)
        val result = KernelResources.prepare(TestSources.elfVmlinux(source))
        val ready =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                result,
                "unexpected ELF result: ${describe(result)}")
        val owner = ready.resources()
        try {
            val dataView = owner.resources().filterIsInstance<ElfDataRegion>().single()
            val failure = assertThrows(IOException::class.java) { dataView.readFully(0, 1) }
            assertEquals("resource.read_failed", failure.message)
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /** Verifies the symbol owner companion retains every descriptor field at its original index. */
    @Test
    fun symbolOwnerCompanionRetainsEveryOriginalIndexDescriptorField() {
        val data = tinyElf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = source(data, reads, closes)
        val result = KernelResources.prepare(TestSources.elfVmlinux(source))
        val ready =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                result,
                "unexpected ELF result: ${describe(result)}")
        val owner = ready.resources()
        try {
            val symbols = owner.resources().filterIsInstance<ElfSymbolTable>().single()
            PreparedResourcesAccess.borrow(listOf(symbols)).use { borrow ->
                val support = borrow.elfSymbolTableSupport(symbols) as ElfSymbolCompanion
                assertEquals((0..6).toList(), support.directory.map { it.index })
                val code = support.directory[5]
                assertNull(code.name, "unrequested directory names remain explicitly unavailable")
                assertEquals(32L, code.nameOffset)
                assertEquals(1L, code.type)
                assertEquals(6L, code.flags)
                assertEquals(0x1000L, code.address)
                assertEquals(606L, code.offset)
                assertEquals(16L, code.size)
                assertTrue(code.validRange)
                val linked = support.stringTable
                assertEquals(4, linked.index)
                assertNull(
                    linked.name, "linked companion name is resolved through the bounded name table")
                assertEquals(3L, linked.type)
                assertEquals(605L, linked.offset)
                assertEquals(1L, linked.size)
            }
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /**
     * Verifies BTF origin retains the full section input while its view and mapping end at the
     * envelope.
     */
    @Test
    fun btfOriginKeepsFullSectionInputWhileViewAndMappingStopAtEnvelope() {
        val original = tinyElf()
        val b = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        val expanded = ByteArray(original.size + 3)
        System.arraycopy(original, 0, expanded, 0, 581)
        System.arraycopy(original, 581, expanded, 584, original.size - 581)
        val shifted = ByteBuffer.wrap(expanded).order(ByteOrder.LITTLE_ENDIAN)
        shifted.putLong(64 + 2 * 64 + 32, 28)
        for (index in 3..6) {
            val entry = 64 + index * 64
            shifted.putLong(entry + 24, b.getLong(entry + 24) + 3)
        }
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = source(expanded, reads, closes)
        val result = KernelResources.prepare(TestSources.elfVmlinux(source))
        val ready =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                result,
                "unexpected ELF result: ${describe(result)}")
        val owner = ready.resources()
        try {
            val btf = owner.resources().filterIsInstance<BtfTable>().single()
            assertEquals(28, btf.origin().sourceLength().toBits())
            assertEquals(25, btf.size())
            assertEquals(28, btf.origin().steps().single().inputLength().toBits())
            assertEquals(25, btf.origin().steps().single().outputByteCount().toBits())
            val mapping =
                assertInstanceOf(
                    CoordinateMapping.Exact::class.java, btf.origin().mappings().single())
            assertEquals(25, mapping.length().toBits())
            assertThrows(IllegalArgumentException::class.java) { btf.readFully(25, 1) }
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /** Summarizes a preparation outcome for assertions. */
    private fun describe(result: PreparationOutcome) =
        when (result) {
            is PreparationOutcome.Ready ->
                "Ready attempts=${
            result.resources().attempts()
        } resourceCount=${result.resources().resources().size}"

            else -> result.toString()
        }

    /** Creates a fault-injecting source with read and close counters. */
    private fun source(
        bytes: ByteArray,
        reads: AtomicInteger,
        closes: AtomicInteger,
        failOffset: Long = -1,
        failClose: Boolean = false,
        afterRead: (Long, Int) -> Unit = { _, _ -> }
    ): ArtifactSource = ArtifactSource {
        object : ArtifactSource.ReadLease {
            /** Returns the source's declared size. */
            override fun size() = bytes.size.toLong()

            /** Reads a requested source range and applies the configured read fault. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads.incrementAndGet()
                if (offset == failOffset) throw IOException("read")
                afterRead(offset, length)
                return ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
            }

            /** Closes the source and increments its close count. */
            override fun close() {
                closes.incrementAndGet()
                if (failClose) throw IOException("close")
            }
        }
    }

    /** Builds the minimal ELF fixture used by preparation tests. */
    private fun tinyElf(): ByteArray {
        val names =
            "\u0000.shstrtab\u0000.BTF\u0000.symtab\u0000.strtab\u0000.text\u0000.data\u0000"
                .toByteArray(Charsets.ISO_8859_1)
        val shoff = 64
        val count = 7
        val nameOffset = shoff + count * 64
        val btfOffset = nameOffset + names.size
        val symOffset = btfOffset + 25
        val strOffset = symOffset + 24
        val textOffset = strOffset + 1
        val dataOffset = textOffset + 16
        val bytes = ByteArray(dataOffset + 16)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        b.put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, shoff.toLong())
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, count.toShort())
            .putShort(62, 1)
        putSection(
            b, shoff, 1, nameIndex(names, ".shstrtab"), names.size, 3, 0, 0, 0, 0, 1, 0, nameOffset)
        putSection(b, shoff, 2, nameIndex(names, ".BTF"), 25, 1, 2, 0, 0, 0, 1, 0, btfOffset)
        putSection(b, shoff, 3, nameIndex(names, ".symtab"), 24, 2, 0, 0, 4, 0, 8, 24, symOffset)
        putSection(b, shoff, 4, nameIndex(names, ".strtab"), 1, 3, 0, 0, 0, 0, 1, 0, strOffset)
        putSection(b, shoff, 5, nameIndex(names, ".text"), 16, 1, 6, 0x1000, 0, 0, 4, 0, textOffset)
        putSection(b, shoff, 6, nameIndex(names, ".data"), 16, 1, 2, 0x2000, 0, 0, 4, 0, dataOffset)
        b.position(nameOffset).put(names)
        b.put(btfOffset, 0x9f.toByte())
            .put(btfOffset + 1, 0xeb.toByte())
            .put(btfOffset + 2, 1.toByte())
            .putInt(btfOffset + 4, 24)
            .putInt(btfOffset + 16, 0)
            .putInt(btfOffset + 20, 1)
        for (index in 0 until 16) {
            b.put(textOffset + index, (0x7f - index).toByte())
            b.put(dataOffset + index, (16 + index).toByte())
        }
        return bytes
    }

    /** Writes one section header with the specified descriptor fields. */
    private fun putSection(
        b: ByteBuffer,
        table: Int,
        index: Int,
        name: Int,
        size: Int,
        type: Int,
        flags: Long,
        address: Long,
        link: Int,
        info: Int,
        alignment: Long,
        entrySize: Long,
        offset: Int
    ) {
        val p = table + index * 64
        b.putInt(p, name)
            .putInt(p + 4, type)
            .putLong(p + 8, flags)
            .putLong(p + 16, address)
            .putLong(p + 24, offset.toLong())
            .putLong(p + 32, size.toLong())
            .putInt(p + 40, link)
            .putInt(p + 44, info)
            .putLong(p + 48, alignment)
            .putLong(p + 56, entrySize)
    }

    /** Finds the byte offset of a section name in the name table. */
    private fun nameIndex(names: ByteArray, value: String): Int {
        val target = value.toByteArray(Charsets.ISO_8859_1)
        for (start in names.indices) {
            if (start + target.size < names.size &&
                target.indices.all { names[start + it] == target[it] } &&
                names[start + target.size] == 0.toByte())
                return start
        }
        error("missing section name $value")
    }
}
