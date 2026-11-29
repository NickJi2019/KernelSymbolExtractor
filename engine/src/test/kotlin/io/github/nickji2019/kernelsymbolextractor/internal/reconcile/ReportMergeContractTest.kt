package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestValidator
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class ReportMergeContractTest {
    @Test fun repeatedProbeAcrossFactsHasOneRawAnswerAndRejectsInconsistentRebuild() {
        val probe = ProbeSpec.BtfMemberOffset("task_struct", listOf("pid"))
        fun fact(key: String) = FactRequirement(key,
            FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true, listOf(probe),
            emptyList(), VerificationPolicy.RequireIndependentFamilies(1))
        val request = ExtractionRequestSet(listOf(fact("first"), fact("second")))
        fun observation(key: String, value: Long) = ProviderObservation.Candidate(key, probe,
            FactValue.OffsetValue(UInt64.fromBits(value), OffsetBase.STRUCT_MEMBER),
            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(12)),
            emptyList())
        val good = BtfReport(request, TestFixtures.producer, ProviderReport(ProviderKind.BTF,
            ProviderTerminalState.COMPLETED, StableCode("provider.test"), TestFixtures.producer,
            emptyList(), listOf(SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), StableCode("source.test"), emptyList(),
                listOf(observation("first", 4), observation("second", 4))))))
        assertTrue(good.memberOffset("task_struct", listOf("pid")).candidateResolution()
            is ProbeLookup.Value)
        val merged = assertInstanceOf(ExtractionOutcome.Completed::class.java,
            ReportMerger.merge(request, listOf(good), TestFixtures.limits()) {
                TestFixtures.producer
            }).report() as MergedReport
        assertEquals(2, merged.facts().size)
        assertThrows(ModelConstructionException::class.java) { BtfReport(request,
            TestFixtures.producer, ProviderReport(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED, StableCode("provider.test"), TestFixtures.producer,
                emptyList(), listOf(SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                    SourceState.READY, UInt64.fromBits(64), StableCode("source.test"), emptyList(),
                    listOf(observation("first", 4), observation("second", 8)))))) }

    }
    private val member = ProbeSpec.BtfMemberOffset("foo", listOf("bar"))
    private val location = EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(12))
    private val limits = TestFixtures.limits()

    private fun request(policy: VerificationPolicy = VerificationPolicy.RequireIndependentFamilies(1),
        probes: List<ProbeSpec> = listOf(member)) = ExtractionRequestSet(listOf(
        FactRequirement("fact.member", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
            true, probes, emptyList(), policy)))

    private fun candidate(probe: ProbeSpec = member, value: FactValue = FactValue.OffsetValue(
        UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER)): ProviderObservation.Candidate =
        ProviderObservation.Candidate("fact.member", probe, value, location, emptyList())

    private fun source(vararg observations: ProviderObservation,
        state: SourceState = SourceState.READY,
        kind: SourceKind = SourceKind.RAW_BTF,
        format: DetectedFormat = DetectedFormat.RAW_BTF): SourceReport =
        SourceReport(kind, format, state, UInt64.fromBits(64), StableCode("source.test"),
            emptyList(), observations.toList())

    private fun provider(vararg sources: SourceReport,
        kind: ProviderKind = ProviderKind.BTF,
        terminal: ProviderTerminalState = ProviderTerminalState.COMPLETED,
        producer: ExtractorBuildIdentity = TestFixtures.producer): ProviderReport =
        ProviderReport(kind, terminal, StableCode("provider.test"), producer,
            emptyList(), sources.toList())

    private fun submitted(request: ExtractionRequestSet, provider: ProviderReport,
        facts: Map<String, DerivedFactResult> = emptyMap()): ProviderExtractionReport = when (provider.kind()) {
        ProviderKind.BTF -> BtfReport(request, provider.producer(), provider)
        ProviderKind.SYMBOL -> SymbolReport(request, provider.producer(), provider)
        ProviderKind.ARM64_DISASSEMBLY -> error("Code records are not provider facts")
        ProviderKind.STATIC_DATA -> StaticDataReport(request, provider.producer(), provider)
    }

    private fun merge(request: ExtractionRequestSet,
        vararg reports: ProviderExtractionReport): MergedReport =
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            ReportMerger.merge(request, reports.toList(), limits) { TestFixtures.producer }).report() as MergedReport

    @Test fun newFactReportUsesOneTypedProjectionAndRejectsDuplicateInput() {
        val query = FactQuery.MemberOffset("fact.member", "foo", listOf("bar"),
            VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val raw = submitted(AnalysisRequestAdapter.toLegacy(request), provider(source(
            candidate(AnalysisRequestAdapter.toLegacy(request).facts().single().probes().single()))))
        val direct = ProviderFactReport(request, raw)
        assertEquals(FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
            direct.result(query).candidates().single().value())
        val completed = KernelExtractors.merge(request, listOf(direct)) as ExtractionOutcome.Completed
        assertEquals(direct.result(query), completed.report().result(query))
        assertTrue(KernelExtractors.merge(request, listOf(direct, direct)) is ExtractionOutcome.Rejected)
        assertTrue(KernelExtractors.merge(request, listOf(direct,
            ProviderFactReport(request, raw))) is ExtractionOutcome.Rejected)
        val different = AnalysisRequest(listOf(FactQuery.MemberOffset("other", "foo", listOf("bar"),
            VerificationPolicy.RequireIndependentFamilies(1))))
        assertTrue(KernelExtractors.merge(different, listOf(direct)) is ExtractionOutcome.Rejected)
    }

    @Test fun publicReportsCanBeReconstructedAndIndependentSameSourceRunsDoNotVoteTwice() {
        val request = request(VerificationPolicy.RequireIndependentFamilies(2))
        val first = submitted(request, provider(source(candidate())))
        val forgedFacts = mapOf("fact.member" to DerivedFactResult(FactResolution.Missing(), emptyList()))
        val second = submitted(request, provider(source(candidate())), forgedFacts)
        val result = merge(request, first, second)
        assertEquals(2, result.providers().size)
        assertEquals(listOf(ProviderKind.BTF, ProviderKind.BTF), result.providers().map { it.kind() })
        val resolved = result.facts()["fact.member"]!!.resolution() as FactResolution.Value
        assertEquals(VerificationLevel.SINGLE_SOURCE, resolved.level())
        assertFalse(resolved.policySatisfied())
    }

    @Test fun differentProbesCountAsRecipesButDuplicateProbeDoesNot() {
        val other = ProbeSpec.BtfMemberOffset("bar", listOf("baz"))
        val request = request(VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.TYPE_INFO, 2),
            listOf(member, other))
        val first = submitted(request, provider(source(candidate(),
            ProviderObservation.Miss("fact.member", other, StableCode("btf.not_found")))))
        val second = submitted(request, provider(source(
            ProviderObservation.Miss("fact.member", member, StableCode("btf.not_found")),
            candidate(other))))
        assertTrue(ReportMerger.merge(request, listOf(first, first), limits) { TestFixtures.producer }
            is ExtractionOutcome.Rejected)
        val resolution = merge(request, first, second).facts()["fact.member"]!!.resolution()
            as FactResolution.Value
        assertTrue(resolution.policySatisfied())
        assertEquals(VerificationLevel.SAME_METHOD, resolution.level())
    }

    @Test fun conflictingValuesAndInvalidCandidateAreRecalculated() {
        val request = request()
        val four = submitted(request, provider(source(candidate())))
        val eight = submitted(request, provider(source(candidate(value = FactValue.OffsetValue(
            UInt64.fromBits(8), OffsetBase.STRUCT_MEMBER)))))
        assertEquals(2, (merge(request, four, eight).facts()["fact.member"]!!.resolution()
            as FactResolution.Conflict).values().size)
        val wrongType = submitted(request, provider(source(candidate(value = FactValue.SignedValue(3)))))
        assertTrue(merge(request, four, wrongType).facts()["fact.member"]!!.resolution()
            is FactResolution.Invalid)
    }

    @Test fun candidateViolatingCallerConstraintIsInvalid() {
        val request = ExtractionRequestSet(listOf(FactRequirement("fact.member",
            FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true, listOf(member),
            listOf(ValueConstraint.NonZero.instance()),
            VerificationPolicy.RequireIndependentFamilies(1))))
        val zero = submitted(request, provider(source(candidate(value = FactValue.OffsetValue(
            UInt64.fromBits(0), OffsetBase.STRUCT_MEMBER)))))
        assertTrue(merge(request, zero).facts()["fact.member"]!!.resolution() is FactResolution.Invalid)
    }

    @Test fun malformedCoverageFamilyAndTerminalAreRejectedAtConstruction() {
        val request = request()
        fun rejected(provider: ProviderReport) = assertThrows(ModelConstructionException::class.java) {
            submitted(request, provider)
        }
        rejected(provider(source()))
        rejected(provider(source(candidate(), ProviderObservation.Miss(
            "fact.member", member, StableCode("missing")))))
        rejected(provider(source(candidate()), terminal = ProviderTerminalState.FAILED))
        rejected(provider(source(candidate()), kind = ProviderKind.SYMBOL))
    }

    @Test fun sourceClaimsAreNotMatchedAndMixedProducersRemainVisible() {
        val request = request()
        val otherProducer = ExtractorBuildIdentity(DistributionKind.LOCAL,
            "other:extractor", "0.2.0", null, SourceTreeState.UNKNOWN)
        val first = submitted(request, provider(source(candidate(),
            kind = SourceKind.ANDROID_BOOT, format = DetectedFormat.RAW_BTF)))
        val second = submitted(request, provider(source(candidate()), producer = otherProducer))
        val result = merge(request, first, second)
        assertEquals(listOf(TestFixtures.producer, otherProducer),
            result.providers().map { it.producer() })
        assertEquals(TestFixtures.producer, result.producer())
        assertEquals(SourceKind.ANDROID_BOOT, result.providers().first().sources().single().sourceKind())
    }

    @Test fun hardFailureRequiresFailedAndUnavailableObservations() {
        val request = request()
        val failed = submitted(request, provider(
            source(ProviderObservation.Unavailable("fact.member", member, StableCode("stopped"))),
            source(ProviderObservation.Failed("fact.member", member, StableCode("btf.malformed")),
                state = SourceState.BTF_CORRUPT), terminal = ProviderTerminalState.FAILED))
        val result = merge(request, failed)
        assertEquals(ProviderTerminalState.FAILED, result.providers().single().terminal())
        assertTrue(result.facts()["fact.member"]!!.resolution() is FactResolution.Missing)
        assertThrows(ModelConstructionException::class.java) { submitted(request, provider(
            source(candidate()),
            source(ProviderObservation.Failed("fact.member", member, StableCode("btf.malformed")),
                state = SourceState.BTF_CORRUPT), terminal = ProviderTerminalState.FAILED)) }
    }

    @Test fun candidateAndNestedSupportBudgetsRejectExcess() {
        val request = request()
        val bounded = TestFixtures.limits(maxCandidatesPerFact = 1, maxEvidenceDependencies = 1,
            maxExpressionDepth = 1)
        val first = submitted(request, provider(source(candidate())))
        assertTrue(ReportMerger.merge(request, listOf(first, first), bounded) is ExtractionOutcome.Rejected)
        val leaf = SupportObservation(member, FactValue.OffsetValue(UInt64.fromBits(4),
            OffsetBase.STRUCT_MEMBER), location, EvidenceFamily.TYPE_INFO, emptyList())
        val nested = SupportObservation(member, leaf.value(), location,
            EvidenceFamily.TYPE_INFO, listOf(leaf))
        val supported = ProviderObservation.Candidate("fact.member", member, leaf.value(),
            location, listOf(nested))
        assertTrue(ReportMerger.merge(request, listOf(submitted(request,
            provider(source(supported)))), bounded) is ExtractionOutcome.Rejected)
    }

    @Test fun derivedFactsKeepCallerKeysAndDependencyOrder() {
        val base = FactRequirement("base", FactValueType.SignedType.instance(), true,
            listOf(ProbeSpec.BtfEnumValue("enumx", "value")), emptyList(),
            VerificationPolicy.RequireIndependentFamilies(1))
        val derived = FactRequirement("derived", FactValueType.SignedType.instance(), true,
            listOf(ProbeSpec.DerivedExpression(CheckedExpression.Add(
                CheckedExpression.Reference("base"),
                CheckedExpression.Constant(FactValue.SignedValue(4))))),
            emptyList(), VerificationPolicy.RequireIndependentFamilies(1))
        val request = ExtractionRequestSet(listOf(base, derived))
        val observation = ProviderObservation.Candidate("base", base.probes().single(),
            FactValue.SignedValue(7), location, emptyList())
        val result = merge(request, submitted(request, provider(source(observation))))
        assertEquals(listOf("base", "derived"), result.facts().keys.toList())
        assertEquals(listOf("base"), result.facts()["derived"]!!.dependencyKeys())
        assertEquals(FactValue.SignedValue(11),
            (result.facts()["derived"]!!.resolution() as FactResolution.Value).value())
    }

    @Test fun derivedDependencyDepthIsStillBounded() {
        val base = FactRequirement("base", FactValueType.SignedType.instance(), true,
            listOf(ProbeSpec.BtfEnumValue("enumx", "value")), emptyList(),
            VerificationPolicy.RequireIndependentFamilies(1))
        fun derived(key: String, dependency: String) = FactRequirement(key,
            FactValueType.SignedType.instance(), true,
            listOf(ProbeSpec.DerivedExpression(CheckedExpression.Reference(dependency))),
            emptyList(), VerificationPolicy.RequireIndependentFamilies(1))
        val request = ExtractionRequestSet(listOf(base, derived("middle", "base"),
            derived("outer", "middle")))
        assertEquals(StableCode("object.limit"),
            RequestValidator.validate(request, TestFixtures.limits(maxExpressionDepth = 2)))
    }
}
