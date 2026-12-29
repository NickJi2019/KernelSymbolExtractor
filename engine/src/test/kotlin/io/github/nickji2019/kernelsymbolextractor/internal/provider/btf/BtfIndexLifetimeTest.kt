/* Checks table-at-a-time collection without changing hard-failure or recovery semantics. */
package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class BtfIndexLifetimeTest {
    private val probes = listOf(
        RequestedProbe("member", ProbeSpec.BtfMemberOffset("foo", listOf("bar"))),
        RequestedProbe("enum", ProbeSpec.BtfEnumValue("enumx", "value")),
        RequestedProbe("layout", ProbeSpec.BtfStructLayout("foo")))

    private fun ready(bytes: ByteArray) = BtfMaterial(
        SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, BtfTarget.AARCH64_LE,
        SourceState.READY, StableCode("provider.completed"), UInt64.fromBits(bytes.size.toLong()),
        emptyList(), TestSources.tableBytes(ByteBuffer.wrap(bytes)))

    private fun unavailable(state: SourceState, reason: String) = BtfMaterial(
        SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, BtfTarget.AARCH64_LE,
        state, StableCode(reason), UInt64.fromBits(100), emptyList(), null)

    private fun partial() = ready(TestFixtures.btf().also {
        // The final enum has an unsupported kind; the earlier int and struct remain framed.
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(68, 31 shl 24)
    })

    private fun collect(materials: List<BtfMaterial>, requested: List<RequestedProbe> = probes) =
        BtfEvidenceProvider.collect(materials, requested, StandardLimits.btf,
            OperationCheckpoint(), TestFixtures.producer)

    @Test
    fun hardSourcesSuppressEveryQueryButPreserveParsedDamageAndFirstHardOrder() {
        val ordinary = listOf(ready(TestFixtures.btf()), partial(), ready(byteArrayOf(0)),
            ready(TestFixtures.enum64Btf(Long.MIN_VALUE, signed = false)))
        val parsed = collect(ordinary).sources()
        assertEquals(listOf(SourceState.READY, SourceState.PARTIAL, SourceState.BTF_CORRUPT,
            SourceState.READY), parsed.map { it.state() })
        assertTrue(parsed[3].observations().any { it is ProviderObservation.Failed })
        val hard = listOf(unavailable(SourceState.BTF_AMBIGUOUS, "btf.ambiguous"),
            unavailable(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded"))
        for (hardOrder in listOf(hard, hard.reversed())) {
            for (position in 0..ordinary.size) {
                val inputs = ordinary.toMutableList().apply { addAll(position, hardOrder) }
                val result = collect(inputs)
                assertEquals(ProviderTerminalState.FAILED, result.terminal())
                assertEquals(hardOrder.first().reasonCode(), result.reasonCode())
                assertEquals(inputs.size, result.sources().size)
                result.sources().forEachIndexed { index, source ->
                    if (index in position until position + hardOrder.size) {
                        assertEquals(inputs[index].state(), source.state())
                        assertTrue(source.observations().all { it is ProviderObservation.Failed })
                    } else {
                        val expected = parsed[if (index < position) index else index - hardOrder.size]
                        assertEquals(expected.state(), source.state())
                        assertEquals(expected.reasonCode(), source.reasonCode())
                        assertEquals(expected.damageObservations(), source.damageObservations())
                        assertEquals(expected.sourceByteCount(), source.sourceByteCount())
                        assertEquals(probes.map {
                            ProviderObservation.Unavailable(it.key, it.probe, expected.reasonCode())
                        }, source.observations())
                    }
                    assertEquals(probes.size, source.observations().size)
                }
            }
        }
    }

    @Test
    fun manyMixedSourcesRetainCompleteReportsInCallerOrder() {
        val inputs = listOf(ready(TestFixtures.btf()), partial(), ready(byteArrayOf(0)),
            unavailable(SourceState.BTF_ABSENT, "btf.no_table"))
        val expected = inputs.map { collect(listOf(it)).sources().single() }
        assertTrue(expected[0].observations().all { it is ProviderObservation.Candidate })
        assertTrue(expected[1].observations().any { it is ProviderObservation.RecoveryCandidate })
        for (ordered in listOf(inputs, inputs.reversed())) {
            val many = List(8) { ordered }.flatten()
            val report = collect(many)
            assertEquals(ProviderTerminalState.COMPLETED, report.terminal())
            assertEquals(many.map { expected[inputs.indexOf(it)] }, report.sources())
        }
    }

    @Test
    fun streamingMemoryParseCannotTurnConfiguredThresholdsIntoHardSourceFailure() {
        val limits = StandardLimits.btf.copy(maxBtfTypesValue = 0,
            maxBtfStringBytesValue = UInt64.fromBits(0), maxTemporaryBytesValue = UInt64.fromBits(0))
        val inputs = listOf(ready(TestFixtures.btf()), partial(), ready(byteArrayOf(0)))
        val report = BtfEvidenceProvider.collect(inputs, probes, limits,
            OperationCheckpoint(), TestFixtures.producer)
        assertEquals(collect(inputs), report)
        assertEquals(listOf(SourceState.READY, SourceState.PARTIAL, SourceState.BTF_CORRUPT),
            report.sources().map { it.state() })
    }

    @Test
    fun noIndexAndEmptyProbeCasesKeepTheirOriginalTerminalMeaning() {
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, collect(emptyList()).terminal())
        val absent = unavailable(SourceState.BTF_ABSENT, "btf.no_table")
        assertEquals("btf.no_table", collect(listOf(absent)).reasonCode().value())
        for (material in listOf(ready(TestFixtures.btf()), partial(), ready(byteArrayOf(0)),
            unavailable(SourceState.TARGET_MISMATCH, "btf.target_mismatch"),
            unavailable(SourceState.PARTIAL, "btf.partial"))) {
            val report = collect(listOf(absent, material), emptyList())
            assertEquals(ProviderTerminalState.COMPLETED, report.terminal())
            assertEquals(2, report.sources().size)
            assertTrue(report.sources().all { it.observations().isEmpty() })
        }
        val damaged = collect(listOf(unavailable(SourceState.PARTIAL, "btf.partial")))
        assertEquals(SourceState.BTF_CORRUPT, damaged.sources().single().state())
        assertEquals("btf.damage_unavailable", damaged.sources().single().reasonCode().value())
    }

    @Test
    fun interruptionStillStopsNormalAndHardFailureCollection() {
        val good = ready(TestFixtures.btf())
        val hard = unavailable(SourceState.BTF_AMBIGUOUS, "btf.ambiguous")
        for (inputs in listOf(listOf(good), listOf(good, hard), listOf(hard, good))) {
            try {
                Thread.currentThread().interrupt()
                assertThrows(OperationStop::class.java) { collect(inputs) }
            } finally {
                Thread.interrupted()
            }
        }
    }
}
