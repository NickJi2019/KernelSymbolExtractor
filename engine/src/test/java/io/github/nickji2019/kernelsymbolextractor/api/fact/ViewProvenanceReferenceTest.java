/*
 * Tests identity preservation, composition, and coordinate mapping in provenance and evidence
 * references.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that provenance retains distinct source objects and conversion views through nested
 * compositions.
 */
final class ViewProvenanceReferenceTest {
    private static final ViewTerminal DONE = ViewTerminal.completed();
    private static final StableCode COMBINE = new StableCode("fixture.view_composition");

    /**
     * Builds a conversion record with explicit input and output extents and its coordinate mapping.
     */
    private static ViewProvenance.Conversion conversion(
            ArtifactConversionOperation operation,
            UInt64 inputOffset,
            UInt64 inputLength,
            UInt64 outputByteCount,
            CoordinateMapping mapping) {
        return new ViewProvenance.Conversion(
                operation,
                inputOffset,
                inputLength,
                DetectedFormat.RAW_BTF,
                outputByteCount,
                mapping);
    }

    /** Creates a source attempt with the requested provider kind for provenance fixtures. */
    private static SourceAttempt source(ProviderKind kind) {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(kind, ProviderTerminalState.COMPLETED);
        SourceKind sourceKind =
                kind == ProviderKind.BTF ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
        DetectedFormat format =
                kind == ProviderKind.BTF ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
        return ObjectReferenceFixtures.source(
                provider, FactScope.kernelImage(), SourceState.READY, sourceKind, format);
    }

    /** Creates a single-source path from its root and leaf attempts. */
    private static ViewProvenance.SingleSourcePath path(SourceAttempt root, SourceAttempt leaf) {
        return new ViewProvenance.SingleSourcePath(root, leaf, List.of(), DONE);
    }

    /** Creates a composite provenance view from two child provenance values. */
    private static ViewProvenance.CompositeView composite(
            ViewProvenance first, ViewProvenance second) {
        return new ViewProvenance.CompositeView(
                COMBINE,
                List.of(
                        new ViewProvenance.Contribution(ContributionRole.BASE, first),
                        new ViewProvenance.Contribution(ContributionRole.OVERLAY, second)),
                DONE);
    }

    /** Associates a provenance view with the source that contributes its evidence. */
    private static EvidenceLocation.ViewAndLeaf location(
            ViewProvenance provenance, SourceAttempt source) {
        return new EvidenceLocation.ViewAndLeaf(range(8), range(24), provenance, source);
    }

    /** Creates an artifact byte-range location beginning at the supplied offset. */
    private static EvidenceLocation.ArtifactByteRange range(long offset) {
        return new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(offset), UInt64.fromBits(4));
    }

    /**
     * Verifies that equally shaped source attempts remain distinct and that evidence identifies the
     * exact source object.
     */
    @Test
    void equalShapedSourcesRemainDistinctAndEvidenceNamesTheSourceObject() {
        SourceAttempt first = source(ProviderKind.BTF);
        SourceAttempt equalLooking = source(ProviderKind.BTF);
        assertNotSame(first, equalLooking);
        assertEquals(first, equalLooking);

        ViewProvenance.SingleSourcePath firstPath = path(first, first);
        ViewProvenance.SingleSourcePath secondPath = path(equalLooking, equalLooking);
        assertEquals(firstPath.steps(), secondPath.steps());
        assertNotSame(firstPath, secondPath);
        assertNotSame(firstPath.source(), secondPath.source());

        ViewProvenance.CompositeView view = composite(firstPath, secondPath);
        EvidenceLocation.ViewAndLeaf evidence = location(view, equalLooking);
        assertSame(view, evidence.provenance());
        assertSame(equalLooking, evidence.source());
        assertSame(secondPath, view.contributions().get(1).inputProvenance());
        assertEquals(Optional.of(equalLooking), view.contributions().get(1).source());
        assertThrows(
                ModelConstructionException.class, () -> location(view, source(ProviderKind.BTF)));
    }

    /** Verifies that nested provenance retains composite children and a shared acyclic subgraph. */
    @Test
    void nestedProvenancePreservesCompositeChildAndSharedAcyclicSubgraph() {
        SourceAttempt baseSource = source(ProviderKind.BTF);
        SourceAttempt overlaySource = source(ProviderKind.SYMBOL);
        ViewProvenance.SingleSourcePath base = path(baseSource, baseSource);
        ViewProvenance.SingleSourcePath overlay = path(overlaySource, overlaySource);
        ViewProvenance.CompositeView inner = composite(base, overlay);
        ViewProvenance.CompositeView outer =
                new ViewProvenance.CompositeView(
                        COMBINE,
                        List.of(
                                new ViewProvenance.Contribution(ContributionRole.BASE, inner),
                                new ViewProvenance.Contribution(ContributionRole.OVERLAY, base)),
                        DONE);

        assertSame(inner, outer.contributions().get(0).inputProvenance());
        assertTrue(
                outer.contributions().get(0).source().isEmpty(),
                "composite provenance must not flatten into a direct source edge");
        assertSame(base, outer.contributions().get(1).inputProvenance());
        assertSame(baseSource, outer.contributions().get(1).source().orElseThrow());
        assertSame(baseSource, location(outer, baseSource).source());
        assertSame(overlaySource, location(outer, overlaySource).source());

        ViewProvenance.CompositeView shared =
                new ViewProvenance.CompositeView(
                        COMBINE,
                        List.of(
                                new ViewProvenance.Contribution(ContributionRole.BASE, inner),
                                new ViewProvenance.Contribution(ContributionRole.OVERLAY, inner)),
                        DONE);
        assertSame(inner, shared.contributions().get(0).inputProvenance());
        assertSame(inner, shared.contributions().get(1).inputProvenance());
    }

    /**
     * Verifies that a completed final contribution names its direct source and a failed
     * contribution cannot be completed.
     */
    @Test
    void finalContributionUsesDirectSourceAndFailedContributionCannotBeCompleted() {
        SourceAttempt baseSource = source(ProviderKind.BTF);
        SourceAttempt overlaySource = source(ProviderKind.SYMBOL);
        ViewProvenance.SingleSourcePath base = path(baseSource, baseSource);
        ViewProvenance.SingleSourcePath overlay = path(overlaySource, overlaySource);
        ViewProvenance.CompositeView composite = composite(base, overlay);
        EvidenceLocation.ViewAndLeaf finalValue = location(composite, overlaySource);
        assertSame(overlaySource, finalValue.source());
        assertEquals(
                24L,
                ((EvidenceLocation.ArtifactByteRange) finalValue.leafLocation()).offset().toBits());

        ProviderAttempt failedProvider =
                ObjectReferenceFixtures.provider(ProviderKind.SYMBOL, ProviderTerminalState.FAILED);
        SourceAttempt failedSource =
                ObjectReferenceFixtures.source(
                        failedProvider,
                        FactScope.kernelImage(),
                        SourceState.READ_FAILED,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT);
        ViewProvenance.SingleSourcePath failed =
                new ViewProvenance.SingleSourcePath(
                        failedSource,
                        failedSource,
                        List.of(),
                        ViewTerminal.failed(new StableCode("fixture.failed")));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ViewProvenance.CompositeView(
                                COMBINE,
                                List.of(
                                        new ViewProvenance.Contribution(
                                                ContributionRole.BASE, base),
                                        new ViewProvenance.Contribution(
                                                ContributionRole.OVERLAY, failed)),
                                DONE));
        ViewProvenance.CompositeView failedComposition =
                new ViewProvenance.CompositeView(
                        COMBINE,
                        List.of(
                                new ViewProvenance.Contribution(ContributionRole.BASE, base),
                                new ViewProvenance.Contribution(ContributionRole.OVERLAY, overlay)),
                        ViewTerminal.failed(new StableCode("fixture.composition_failed")));
        assertSame(base, failedComposition.contributions().get(0).inputProvenance());
        assertSame(overlay, failedComposition.contributions().get(1).inputProvenance());
        assertThrows(
                ModelConstructionException.class, () -> location(failedComposition, overlaySource));
    }

    /** Verifies exact-prefix conversion mappings for ELF BTF sections and DTBO FDT views. */
    @Test
    void conversionExactPrefixIsReservedForElfBtfSectionAndDtboFdtView() {
        UInt64 input = UInt64.fromBits(128);
        UInt64 inputLength = UInt64.fromBits(64);
        UInt64 output = UInt64.fromBits(24);
        ViewProvenance.Conversion elfPrefix =
                conversion(
                        ArtifactConversionOperation.ELF_BTF_SECTION,
                        input,
                        inputLength,
                        output,
                        new CoordinateMapping.Exact(input, UInt64.fromBits(0), output));
        assertEquals(output, ((CoordinateMapping.Exact) elfPrefix.mapping()).length());

        ViewProvenance.Conversion dtboPrefix =
                conversion(
                        ArtifactConversionOperation.DTBO_ENTRY_SLICE,
                        input,
                        inputLength,
                        output,
                        new CoordinateMapping.Exact(input, UInt64.fromBits(0), output));
        assertEquals(output, ((CoordinateMapping.Exact) dtboPrefix.mapping()).length());

        ViewProvenance.Conversion paddedDtboLegacy =
                conversion(
                        ArtifactConversionOperation.DTBO_ENTRY_SLICE,
                        input,
                        inputLength,
                        inputLength,
                        new CoordinateMapping.Exact(input, UInt64.fromBits(0), inputLength));
        assertEquals(inputLength, ((CoordinateMapping.Exact) paddedDtboLegacy.mapping()).length());

        ViewProvenance.Conversion paddedLegacyElfExact =
                conversion(
                        ArtifactConversionOperation.ELF_BTF_SECTION,
                        input,
                        inputLength,
                        output,
                        new CoordinateMapping.Exact(input, UInt64.fromBits(0), inputLength));
        assertEquals(
                inputLength, ((CoordinateMapping.Exact) paddedLegacyElfExact.mapping()).length());

        ViewProvenance.Conversion oldFullExact =
                conversion(
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        input,
                        inputLength,
                        inputLength,
                        new CoordinateMapping.Exact(input, UInt64.fromBits(0), inputLength));
        assertEquals(inputLength, ((CoordinateMapping.Exact) oldFullExact.mapping()).length());

        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.IMAGE_BTF_SLICE,
                                input,
                                inputLength,
                                output,
                                new CoordinateMapping.Exact(input, UInt64.fromBits(0), output)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.DTBO_ENTRY_SLICE,
                                input,
                                inputLength,
                                output,
                                new CoordinateMapping.Exact(input, UInt64.fromBits(1), output)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.DTBO_ENTRY_SLICE,
                                input,
                                inputLength,
                                output,
                                new CoordinateMapping.Exact(
                                        input, UInt64.fromBits(0), UInt64.fromBits(25))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.ELF_BTF_SECTION,
                                input,
                                inputLength,
                                output,
                                new CoordinateMapping.Exact(input, UInt64.fromBits(1), output)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.ELF_BTF_SECTION,
                                input,
                                inputLength,
                                inputLength,
                                new CoordinateMapping.Exact(input, UInt64.fromBits(0), output)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.ELF_BTF_SECTION,
                                input,
                                inputLength,
                                UInt64.fromBits(25),
                                new CoordinateMapping.Exact(
                                        input, UInt64.fromBits(0), UInt64.fromBits(24))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        conversion(
                                ArtifactConversionOperation.ELF_BTF_SECTION,
                                UInt64.fromBits(-1L),
                                UInt64.fromBits(2),
                                UInt64.fromBits(1),
                                new CoordinateMapping.ContainerRangeOnly(
                                        UInt64.fromBits(-1L), UInt64.fromBits(2))));

        ViewProvenance.Conversion nearUnsignedEnd =
                conversion(
                        ArtifactConversionOperation.GZIP_DECOMPRESS,
                        UInt64.fromBits(-2L),
                        UInt64.fromBits(1),
                        UInt64.fromBits(1),
                        new CoordinateMapping.ContainerRangeOnly(
                                UInt64.fromBits(-2L), UInt64.fromBits(1)));
        assertEquals(UInt64.fromBits(-2L), nearUnsignedEnd.inputOffset());
    }
}
