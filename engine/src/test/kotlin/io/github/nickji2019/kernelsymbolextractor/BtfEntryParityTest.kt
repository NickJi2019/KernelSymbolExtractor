package io.github.nickji2019.kernelsymbolextractor

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.provider.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Characterizes the two existing public stream routes; neither route substitutes for the other. */
class BtfEntryParityTest {
    private val request = AnalysisRequest(listOf(
        FactQuery.memberOffset("foo", "bar"), FactQuery.typeSize("foo"),
        FactQuery.structLayout("foo")))

    @Test
    fun preparedAndDirectKeepEveryRecordForValidAbsentAndDamagedBootTables() {
        val valid = TestFixtures.btf()
        val badHeader = valid.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 0) }
        val badString = (valid + byteArrayOf(0xff.toByte(), 0)).also {
            val buffer = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(20, buffer.getInt(20) + 2)
        }
        val badTerminator = valid.copyOf().also { it[it.lastIndex] = 'x'.code.toByte() }
        for ((ordinal, table) in listOf(valid, null, badHeader, badString, badTerminator, valid.copyOf(12)).withIndex()) {
            val input = KernelSource.androidBoot(ByteBuffer.wrap(TestFixtures.boot(TestFixtures.image(table))))
            val direct = ArrayList<KernelRecord>()
            val directOutcome = KernelBtfConversions.scan(request, input, BtfTarget.AARCH64_LE, direct::add)
            val preparation = KernelResources.prepare(input)
            assertInstanceOf(PreparationOutcome.Ready::class.java, preparation)
            (preparation as PreparationOutcome.Ready).resources().use { owner ->
                val image = owner.resources().filterIsInstance<Arm64Image>().single()
                val prepared = ArrayList<KernelRecord>()
                val preparedOutcome = KernelExtractors.btf().scan(request, image, prepared::add)
                assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome)
                assertEquals(directOutcome, preparedOutcome, "terminal case $ordinal")
                assertEquals(direct, prepared, "full records case $ordinal")
                assertFalse(prepared.isEmpty())
                val layout = direct.filterIsInstance<KernelRecord.FactEnd>().single { it.factOrdinal() == 2 }
                when (ordinal) {
                    0, 3 -> assertInstanceOf(KernelRecord.FactEnd.Value::class.java, layout)
                    1 -> assertInstanceOf(KernelRecord.FactEnd.Unavailable::class.java, layout)
                    else -> assertInstanceOf(KernelRecord.FactEnd.Partial::class.java, layout)
                }
            }
        }
    }

    private fun scanOccurrences(tables: List<ByteArray>): List<KernelRecord> {
        val payload = java.io.ByteArrayOutputStream()
        for (table in tables) {
            payload.write(table)
            payload.write(ByteArray(8))
        }
        val boot = TestFixtures.boot(TestFixtures.image(payload.toByteArray()))
        val input = KernelSource.androidBoot(ByteBuffer.wrap(boot))
        val direct = ArrayList<KernelRecord>()
        val outcome = KernelBtfConversions.scan(request, input, BtfTarget.AARCH64_LE, direct::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        (KernelResources.prepare(input) as PreparationOutcome.Ready).resources().use { owner ->
            val prepared = ArrayList<KernelRecord>()
            val image = owner.resources().filterIsInstance<Arm64Image>().single()
            assertEquals(outcome, KernelExtractors.btf().scan(request, image, prepared::add))
            assertEquals(direct, prepared)
        }
        assertEquals(tables.size, direct.filterIsInstance<KernelRecord.SourceEnd>().size)
        assertEquals(3, direct.filterIsInstance<KernelRecord.FactEnd>().size)
        return direct
    }

    @Test
    fun everyRecoveryReferenceSurvivesRepeatedDamageExactlyOnceInSourceOrder() {
        val valid = TestFixtures.btf()
        val bad = valid.clone().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 0) }
        val recovered = valid + byteArrayOf(-1, 0)
        val header = ByteBuffer.wrap(recovered).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(20, header.getInt(20) + 2)
        for (tables in listOf(listOf(recovered, bad, bad), listOf(recovered, recovered, bad))) {
            for (order in listOf(tables, tables.reversed())) {
                val records = scanOccurrences(order)
                val partials = records.filterIsInstance<KernelRecord.FactEnd.Partial>()
                assertEquals(3, partials.size)
                for (end in partials) {
                    val expected = order.indices.filter { order[it] === recovered }.map {
                        KernelRecord.CandidateRef(KernelRecord.SourceRef(0, it), end.factOrdinal(), 0, 0)
                    }
                    assertEquals(expected, end.unresolvedRecoveryCandidates())
                }
            }
        }
    }

    @Test
    fun readyScalarAndLayoutWinnersTakePrecedenceInEitherOrder() {
        val valid = TestFixtures.btf()
        val recovered = valid + byteArrayOf(-1, 0)
        val header = ByteBuffer.wrap(recovered).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(20, header.getInt(20) + 2)
        val different = valid.clone().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(48, 24).putInt(60, 64)
        }
        for (ready in listOf(valid, different)) {
            for (order in listOf(listOf(ready, recovered), listOf(recovered, ready))) {
                val records = scanOccurrences(order)
                assertEquals(3, records.filterIsInstance<KernelRecord.RecoveryCandidate>().size)
                val values = records.filterIsInstance<KernelRecord.FactEnd.Value>()
                assertEquals(3, values.size)
                for (value in values) {
                    assertEquals(order.indexOf(ready), value.winner().source().sourceOrdinal())
                }
            }
        }
    }

    @Test
    fun actualSinkExceptionOnDamagedLayoutStillFailsBothRoutes() {
        val damaged = TestFixtures.btf().also { it[it.lastIndex] = 'x'.code.toByte() }
        val input = KernelSource.androidBoot(ByteBuffer.wrap(TestFixtures.boot(TestFixtures.image(damaged))))
        val calls = AtomicInteger()
        val sink = KernelRecordSink { record ->
            if (record is KernelRecord.FactEnd.Partial && record.factOrdinal() == 2) {
                calls.incrementAndGet()
                throw IOException("controlled sink failure")
            }
        }
        val direct = KernelBtfConversions.scan(request, input, BtfTarget.AARCH64_LE, sink)
        assertEquals(1, calls.get())
        val failed = direct as ExtractionOutcome.Failed
        assertEquals("scan.sink_failed", failed.failure().detailCode().value())
        (KernelResources.prepare(input) as PreparationOutcome.Ready).resources().use { owner ->
            val image = owner.resources().filterIsInstance<Arm64Image>().single()
            assertEquals(direct, KernelExtractors.btf().scan(request, image, sink))
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun bothRoutesKeepReadFailureAndCloseTheirOwnLease() {
        val bytes = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        for (preparedRoute in listOf(false, true)) {
            val fail = AtomicBoolean(!preparedRoute)
            val closes = AtomicInteger()
            val source = TestSources.androidBoot(ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = bytes.size.toLong()
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (fail.get()) throw IOException("controlled read failure")
                        return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                    }
                    override fun close() { closes.incrementAndGet() }
                }
            })
            val records = ArrayList<KernelRecord>()
            if (preparedRoute) {
                val preparation = KernelResources.prepare(source)
                assertInstanceOf(PreparationOutcome.Ready::class.java, preparation)
                (preparation as PreparationOutcome.Ready).resources().use { owner ->
                    fail.set(true)
                    val image = owner.resources().filterIsInstance<Arm64Image>().single()
                    KernelExtractors.btf().scan(request, image, records::add)
                }
            } else KernelBtfConversions.scan(request, source, BtfTarget.AARCH64_LE, records::add)
            assertEquals(SourceState.READ_FAILED, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertTrue(records.none { it is KernelRecord.FactEnd.Value })
            assertEquals(1, closes.get())
        }
    }

    @Test
    fun cancellationBeforeScanDoesNotLeakAnOpenedPreparedLease() {
        val bytes = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        for (preparedRoute in listOf(false, true)) {
            val opens = AtomicInteger()
            val closes = AtomicInteger()
            val source = TestSources.androidBoot(ArtifactSource {
                opens.incrementAndGet()
                object : ArtifactSource.ReadLease {
                    override fun size() = bytes.size.toLong()
                    override fun readFully(offset: Long, length: Int) =
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                    override fun close() { closes.incrementAndGet() }
                }
            })
            val owner = if (preparedRoute) {
                val preparation = KernelResources.prepare(source)
                assertInstanceOf(PreparationOutcome.Ready::class.java, preparation)
                (preparation as PreparationOutcome.Ready).resources()
            } else null
            try {
                Thread.currentThread().interrupt()
                val outcome = if (owner == null)
                    KernelBtfConversions.scan(request, source, BtfTarget.AARCH64_LE) { fail("cancelled scan emitted a record") }
                else KernelExtractors.btf().scan(request, owner.resources().filterIsInstance<Arm64Image>().single()) {
                    fail("cancelled scan emitted a record")
                }
                assertInstanceOf(ExtractionOutcome.Cancelled::class.java, outcome)
            } finally {
                Thread.interrupted()
                owner?.close()
            }
            assertEquals(if (preparedRoute) 1 else 0, opens.get())
            assertEquals(opens.get(), closes.get())
        }
    }
}
