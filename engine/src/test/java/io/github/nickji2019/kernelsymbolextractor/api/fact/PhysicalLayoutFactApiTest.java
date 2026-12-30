/*
 * Checks physical-layout query, value, evidence, and report contracts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises typed physical-layout queries and evidence composition. */
final class PhysicalLayoutFactApiTest {
    /** Creates a physical-region result with its requested value, source, and evidence method. */
    private static FactResult<FactValue.PhysicalRegionValue> regionResult(
            FactQuery.PhysicalRegion query,
            FactValue.PhysicalRegionValue value,
            SourceAttempt source,
            EvidenceMethod method) {
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        method,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.PhysicalRegionValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
    }

    /** Checks physical ranges require positive size and a checked unsigned exclusive end. */
    @Test
    void physicalRangeRequiresPositiveSizeAndCheckedUnsignedExclusiveEnd() {
        PhysicalRange ordinary =
                new PhysicalRange(UInt64.fromBits(0x1000), UInt64.fromBits(0x2000));
        assertEquals(UInt64.fromBits(0x1000), ordinary.base());
        assertEquals(UInt64.fromBits(0x2000), ordinary.size());
        assertDoesNotThrow(
                () ->
                        new PhysicalRange(
                                UInt64.fromBits(0x7fff_ffff_ffff_ffffL), UInt64.fromBits(1)));
        assertDoesNotThrow(() -> new PhysicalRange(UInt64.fromBits(0), UInt64.fromBits(-1L)));
        assertThrows(
                ModelConstructionException.class,
                () -> new PhysicalRange(UInt64.fromBits(0), UInt64.fromBits(0)));
        assertThrows(
                ModelConstructionException.class,
                () -> new PhysicalRange(UInt64.fromBits(-1L), UInt64.fromBits(1)));
        assertThrows(
                ModelConstructionException.class,
                () -> new PhysicalRange(UInt64.fromBits(-2L), UInt64.fromBits(2)));
    }

    /**
     * Checks physical-layout query kinds stay distinct and bind only kernel-image-selected views.
     */
    @Test
    void queriesAreDistinctTypedAndBindOnlyKernelImageSelectedViews() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

        assertEquals(FactScope.kernelImage(), region.scope());
        assertEquals(FactKind.PHYSICAL_REGION, region.factKind());
        assertEquals(FactKind.KERNEL_PHYSICAL_LOAD, load.factKind());
        assertEquals(FactKind.KERNEL_PHYSICAL_OFFSET, offset.factKind());
        assertEquals(FactValue.PhysicalRegionValue.class, region.valueClass());
        assertEquals(FactValue.PhysicalAddressValue.class, load.valueClass());
        assertEquals(FactValue.PhysicalAddressValue.class, offset.valueClass());
        assertNotEquals(load, offset);
        assertEquals(
                "physical_layout.firmware_memory_map.region",
                EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, region).recipeCode().value());
        assertEquals(
                FactKind.KERNEL_PHYSICAL_LOAD,
                EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, load)
                        .supportedFactKinds()
                        .iterator()
                        .next());
        assertEquals(
                FactKind.KERNEL_PHYSICAL_OFFSET,
                EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, offset)
                        .supportedFactKinds()
                        .iterator()
                        .next());
        assertEquals(
                EvidenceFamily.IMAGE_METADATA,
                ProviderProbeCatalog.family(ProviderKind.PHYSICAL_LAYOUT));
        assertTrue(
                FactValueRules.matchesType(
                        new FactValue.PhysicalRegionValue(
                                "Kernel",
                                new PhysicalRange(
                                        UInt64.fromBits(0x1000), UInt64.fromBits(0x1000))),
                        new FactValueType.PhysicalRegionType()));
        assertTrue(
                FactValueRules.matchesType(
                        new FactValue.PhysicalAddressValue(UInt64.fromBits(0x1000)),
                        new FactValueType.PhysicalAddressType()));
        assertFalse(
                FactValueRules.matchesType(
                        new FactValue.PhysicalRegionValue(
                                "Kernel",
                                new PhysicalRange(
                                        UInt64.fromBits(0x1000), UInt64.fromBits(0x1000))),
                        new FactValueType.PhysicalAddressType()));
        assertEquals(
                java.util.List.of(region, load, offset),
                AnalysisRequest.of(region, load, offset).queries());

        assertThrows(ModelConstructionException.class, () -> FactQuery.physicalRegion(view, ""));
        assertThrows(
                ModelConstructionException.class, () -> FactQuery.physicalRegion(view, "Kërnel"));
        assertThrows(
                ModelConstructionException.class,
                () -> FactQuery.physicalRegion(view, "x".repeat(33)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactQuery.PhysicalRegion(
                                FactScope.kernelModule("vendor"), view, "Kernel"));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactQuery.KernelPhysicalLoad(FactScope.kernelModule("vendor"), view));
    }

    /** Checks physical-region labels and immutable range semantics. */
    @Test
    void physicalRegionValueUsesTheSameLabelContractAndImmutableRange() {
        PhysicalRange range = new PhysicalRange(UInt64.fromBits(4), UInt64.fromBits(8));
        assertEquals(
                new FactValue.PhysicalRegionValue("Kernel", range),
                new FactValue.PhysicalRegionValue("Kernel", range));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactValue.PhysicalRegionValue("non-ascii-λ", range));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactValue.PhysicalRegionValue("x".repeat(33), range));
    }

    /** Checks typed provider and combined reports accept physical-layout evidence. */
    @Test
    void typedProviderAndCombinedReportsAcceptPhysicalLayoutEvidence() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        FactQuery.PhysicalRegion query =
                FactQuery.physicalRegion(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)), "Kernel");
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.PHYSICAL_LAYOUT, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                ObjectReferenceFixtures.source(
                        provider,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.ELF_DEVICE_TREES,
                        DetectedFormat.ELF);
        EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, query);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        method,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        java.util.List.of());
        FactValue.PhysicalRegionValue value =
                new FactValue.PhysicalRegionValue(
                        "Kernel",
                        new PhysicalRange(
                                UInt64.fromBits(0xA8000000L), UInt64.fromBits(0x10000000)));
        ValueCandidate<FactValue.PhysicalRegionValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, java.util.List.of(evidence));
        FactEntry<FactValue.PhysicalRegionValue> entry =
                new FactEntry<>(
                        query,
                        new FactResult<>(
                                FactState.VALUE,
                                true,
                                java.util.List.of(candidate),
                                java.util.List.of(),
                                java.util.List.of()));

        ProviderFactReport providerReport =
                new ProviderFactReport(
                        AnalysisRequest.of(query),
                        ObjectReferenceFixtures.PRODUCER,
                        ProviderKind.PHYSICAL_LAYOUT,
                        java.util.List.of(entry),
                        java.util.List.of(source),
                        provider);
        CombinedFactReport combined =
                CombinedFactReport.merge(
                        providerReport.request(),
                        providerReport.producer(),
                        java.util.List.of(providerReport));

        assertEquals(FactState.VALUE, combined.result(query).state());
        assertTrue(combined.result(query).usable());
        assertEquals(method, combined.result(query).candidates().get(0).evidence().get(0).method());
    }

    /**
     * Checks region entries name the exact requested label and use an approved physical-layout
     * recipe.
     */
    @Test
    void regionEntryRequiresTheExactRequestedLabelAndApprovedPhysicalLayoutRecipe() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        FactQuery.PhysicalRegion query =
                FactQuery.physicalRegion(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)), "Kernel");
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.PHYSICAL_LAYOUT, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                ObjectReferenceFixtures.source(
                        provider,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.ELF_DEVICE_TREES,
                        DetectedFormat.ELF);
        PhysicalRange range = new PhysicalRange(UInt64.fromBits(0x1000), UInt64.fromBits(0x1000));

        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactEntry<>(
                                query,
                                regionResult(
                                        query,
                                        new FactValue.PhysicalRegionValue("kernel", range),
                                        source,
                                        EvidenceMethod.forQuery(
                                                ProviderKind.PHYSICAL_LAYOUT, query))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new SupportingFact<>(
                                query,
                                regionResult(
                                        query,
                                        new FactValue.PhysicalRegionValue("kernel", range),
                                        source,
                                        EvidenceMethod.forQuery(
                                                ProviderKind.PHYSICAL_LAYOUT, query))));

        EvidenceMethod unapproved =
                new EvidenceMethod(
                        ProviderKind.PHYSICAL_LAYOUT,
                        EvidenceFamily.IMAGE_METADATA,
                        new StableCode("physical_layout.other_region"),
                        Set.of(FactKind.PHYSICAL_REGION));
        FactResult<FactValue.PhysicalRegionValue> invalidMethod =
                regionResult(
                        query,
                        new FactValue.PhysicalRegionValue("Kernel", range),
                        source,
                        unapproved);
        assertThrows(
                ModelConstructionException.class, () -> new SupportingFact<>(query, invalidMethod));
        assertThrows(ModelConstructionException.class, () -> new FactEntry<>(query, invalidMethod));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                AnalysisRequest.of(query),
                                ObjectReferenceFixtures.PRODUCER,
                                ProviderKind.PHYSICAL_LAYOUT,
                                List.of(
                                        new FactEntry<>(
                                                query,
                                                regionResult(
                                                        query,
                                                        new FactValue.PhysicalRegionValue(
                                                                "Kernel", range),
                                                        source,
                                                        unapproved))),
                                List.of(source),
                                provider));
    }

    /** Checks physical-load and physical-offset results cannot contain candidates. */
    @Test
    void physicalLoadAndOffsetContractsDoNotAllowCandidates() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);
        FactResult<FactValue.PhysicalAddressValue> noCandidate =
                new FactResult<>(FactState.NO_CANDIDATE, true, List.of(), List.of(), List.of());
        assertDoesNotThrow(() -> new FactEntry<>(load, noCandidate));
        assertDoesNotThrow(() -> new FactEntry<>(offset, noCandidate));

        FactValue.PhysicalAddressValue address =
                new FactValue.PhysicalAddressValue(UInt64.fromBits(0x1000));
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.PHYSICAL_LAYOUT, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                ObjectReferenceFixtures.source(
                        provider,
                        load.scope(),
                        SourceState.READY,
                        SourceKind.ELF_DEVICE_TREES,
                        DetectedFormat.ELF);
        EvidenceMethod unapproved =
                new EvidenceMethod(
                        ProviderKind.PHYSICAL_LAYOUT,
                        EvidenceFamily.IMAGE_METADATA,
                        new StableCode("physical_layout.kernel_address"),
                        Set.of(FactKind.KERNEL_PHYSICAL_LOAD));
        CandidateEvidence evidence =
                new CandidateEvidence(
                        load.factKind(),
                        unapproved,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.PhysicalAddressValue> candidate =
                new ValueCandidate<>(
                        address, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactEntry<>(
                                load,
                                new FactResult<>(
                                        FactState.VALUE,
                                        true,
                                        List.of(candidate),
                                        List.of(),
                                        List.of())));
        EvidenceMethod offsetMethod =
                new EvidenceMethod(
                        ProviderKind.PHYSICAL_LAYOUT,
                        EvidenceFamily.IMAGE_METADATA,
                        new StableCode("physical_layout.kernel_offset"),
                        Set.of(FactKind.KERNEL_PHYSICAL_OFFSET));
        CandidateEvidence offsetEvidence =
                new CandidateEvidence(
                        offset.factKind(),
                        offsetMethod,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.PhysicalAddressValue> offsetCandidate =
                new ValueCandidate<>(
                        address, VerificationLevel.SINGLE_SOURCE, true, List.of(offsetEvidence));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactEntry<>(
                                offset,
                                new FactResult<>(
                                        FactState.VALUE,
                                        true,
                                        List.of(offsetCandidate),
                                        List.of(),
                                        List.of())));
    }

    /**
     * Checks supporting facts can provide independent provider evidence for physical load and
     * offset.
     */
    @Test
    void supportingFactsAllowIndependentProviderEvidenceForPhysicalLoadAndOffset() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                ObjectReferenceFixtures.source(
                        provider,
                        load.scope(),
                        SourceState.READY,
                        SourceKind.ELF_DEVICE_TREES,
                        DetectedFormat.ELF);
        FactValue.PhysicalAddressValue address =
                new FactValue.PhysicalAddressValue(UInt64.fromBits(0x1000));

        EvidenceMethod loadMethod =
                new EvidenceMethod(
                        ProviderKind.BTF,
                        ProviderProbeCatalog.family(ProviderKind.BTF),
                        new StableCode("btf.physical_load"),
                        Set.of(load.factKind()));
        CandidateEvidence loadEvidence =
                new CandidateEvidence(
                        load.factKind(),
                        loadMethod,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.PhysicalAddressValue> loadCandidate =
                new ValueCandidate<>(
                        address, VerificationLevel.SINGLE_SOURCE, true, List.of(loadEvidence));
        FactResult<FactValue.PhysicalAddressValue> loadResult =
                new FactResult<>(
                        FactState.VALUE, true, List.of(loadCandidate), List.of(), List.of());
        assertDoesNotThrow(() -> new SupportingFact<>(load, loadResult));

        EvidenceMethod offsetMethod =
                new EvidenceMethod(
                        ProviderKind.BTF,
                        ProviderProbeCatalog.family(ProviderKind.BTF),
                        new StableCode("btf.physical_offset"),
                        Set.of(offset.factKind()));
        CandidateEvidence offsetEvidence =
                new CandidateEvidence(
                        offset.factKind(),
                        offsetMethod,
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.PhysicalAddressValue> offsetCandidate =
                new ValueCandidate<>(
                        address, VerificationLevel.SINGLE_SOURCE, true, List.of(offsetEvidence));
        FactResult<FactValue.PhysicalAddressValue> offsetResult =
                new FactResult<>(
                        FactState.VALUE, true, List.of(offsetCandidate), List.of(), List.of());
        assertDoesNotThrow(() -> new SupportingFact<>(offset, offsetResult));
    }

    /** Provides an unopened source for physical-layout provider tests. */
    private static final class EmptySource implements ArtifactSource {
        /** Returns an unopened lease so physical-layout tests can verify the no-input path. */
        @Override
        public ReadLease openRead() {
            throw new UnsupportedOperationException();
        }
    }
}
