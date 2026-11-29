package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class CandidateReconcilerTest {
    private val btfProbe = ProbeSpec.BtfTypeSize("cred")
    private val symbolProbe = ProbeSpec.SymbolAddress("cred", AddressSpace.TEXT_RELATIVE)
    private val value = FactValue.OffsetValue(UInt64.fromBits(176), OffsetBase.TYPE_SIZE)
    private val location = EvidenceLocation.ArtifactByteRange(UInt64.fromBits(4), UInt64.fromBits(8))

    private fun request(vararg probes: ProbeSpec, minimum: Int = 1) = ExtractionRequestSet(listOf(
        FactRequirement("fact", FactValueType.OffsetType(OffsetBase.TYPE_SIZE), true,
            probes.toList(), emptyList(), VerificationPolicy.RequireIndependentFamilies(minimum))))

    private fun run(ordinal: Int, kind: ProviderKind, probe: ProbeSpec,
        found: FactValue = value): ProviderAttempt.Completed {
        val observation = ProviderObservation.Candidate("fact", probe, found, location, emptyList())
        val source = SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, SourceState.READY,
            UInt64.fromBits(64), StableCode("test.ready"), emptyList(), listOf(observation))
        val report = ProviderReport(kind, ProviderTerminalState.COMPLETED, StableCode("test.ready"),
            TestFixtures.producer, emptyList(), listOf(source))
        return ProviderAttempt.Completed(ordinal, report)
    }

    @Test fun equalEvidenceGroupsAndRepeatedRecipeDoesNotIncreaseConfidence() {
        val request = request(btfProbe)
        val report = CandidateReconciler.reconcile(request, TestFixtures.producer,
            listOf(run(0, ProviderKind.BTF, btfProbe), run(1, ProviderKind.BTF, btfProbe)))
        val fact = report.fact("fact") as CandidateResult<*>
        assertEquals(FactState.VALUE, fact.state())
        assertEquals(1, fact.candidates().size)
        assertEquals(2, fact.candidates().single().evidence().size)
        assertEquals(VerificationLevel.SINGLE_SOURCE, fact.candidates().single().confidence())
        assertTrue(fact.usable())
        assertEquals(2, report.providers().size)
    }

    @Test fun incompatibleCrossFamilyRequestIsRejectedBeforeProjection() {
        val request = request(btfProbe, symbolProbe, minimum = 2)
        assertThrows(ModelConstructionException::class.java) {
            CandidateReconciler.reconcile(request, TestFixtures.producer,
                listOf(run(0, ProviderKind.BTF, btfProbe),
                    run(1, ProviderKind.SYMBOL, symbolProbe)))
        }
    }

    @Test fun differingValuesStaySeparateAndCannotBeUsed() {
        val request = request(btfProbe)
        val report = CandidateReconciler.reconcile(request, TestFixtures.producer, listOf(
            run(0, ProviderKind.BTF, btfProbe),
            run(1, ProviderKind.BTF, btfProbe,
                FactValue.OffsetValue(UInt64.fromBits(184), OffsetBase.TYPE_SIZE))))
        val fact = report.fact("fact") as CandidateResult<*>
        assertEquals(FactState.CONFLICT, fact.state())
        assertEquals(2, fact.candidates().size)
        assertFalse(fact.usable())
    }

    @Test fun failedCallKeepsCandidateButMarksItIncomplete() {
        val request = request(btfProbe)
        val failed = ProviderAttempt.Stopped(1, ProviderKind.BTF,
            ProviderAttempt.State.FAILED, StableCode("source.failed"))
        val fact = CandidateReconciler.reconcile(request, TestFixtures.producer,
            listOf(run(0, ProviderKind.BTF, btfProbe), failed)).fact("fact") as CandidateResult<*>
        assertEquals(FactState.VALUE, fact.state())
        assertFalse(fact.complete())
        assertFalse(fact.usable())
        assertEquals(1, fact.candidates().size)
    }
}
