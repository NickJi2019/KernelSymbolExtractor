package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ViewProvenanceReferenceTest {
    private static final ViewTerminal DONE = ViewTerminal.completed();
    private static final StableCode COMBINE = new StableCode("fixture.view_composition");

    @Test void equalShapedSourcesRemainDistinctAndEvidenceNamesTheSourceObject() {
        SourceAttempt first = source(ProviderKind.BTF);
        SourceAttempt equalLooking = source(ProviderKind.BTF);
        assertNotSame(first, equalLooking);
        assertNotEquals(first, equalLooking);

        ViewProvenance.SingleSourcePath firstPath = path(first, first);
        ViewProvenance.SingleSourcePath secondPath = path(equalLooking, equalLooking);
        assertEquals(firstPath.steps(), secondPath.steps());
        assertNotSame(firstPath, secondPath);
        assertNotEquals(firstPath.source(), secondPath.source());

        ViewProvenance.CompositeView view = composite(firstPath, secondPath);
        EvidenceLocation.ViewAndLeaf evidence = location(view, equalLooking);
        assertSame(view, evidence.provenance());
        assertSame(equalLooking, evidence.source());
        assertSame(secondPath, view.contributions().get(1).inputProvenance());
        assertEquals(Optional.of(equalLooking), view.contributions().get(1).source());
        assertThrows(ModelConstructionException.class, () -> location(view, source(ProviderKind.BTF)));
    }

    @Test void nestedProvenancePreservesCompositeChildAndSharedAcyclicSubgraph() {
        SourceAttempt baseSource = source(ProviderKind.BTF);
        SourceAttempt overlaySource = source(ProviderKind.SYMBOL);
        ViewProvenance.SingleSourcePath base = path(baseSource, baseSource);
        ViewProvenance.SingleSourcePath overlay = path(overlaySource, overlaySource);
        ViewProvenance.CompositeView inner = composite(base, overlay);
        ViewProvenance.CompositeView outer = new ViewProvenance.CompositeView(COMBINE, List.of(
                new ViewProvenance.Contribution(ContributionRole.BASE, inner),
                new ViewProvenance.Contribution(ContributionRole.OVERLAY, base)), DONE);

        assertSame(inner, outer.contributions().get(0).inputProvenance());
        assertTrue(outer.contributions().get(0).source().isEmpty(),
                "composite provenance must not flatten into a direct source edge");
        assertSame(base, outer.contributions().get(1).inputProvenance());
        assertSame(baseSource, outer.contributions().get(1).source().orElseThrow());
        assertSame(baseSource, location(outer, baseSource).source());
        assertSame(overlaySource, location(outer, overlaySource).source());

        ViewProvenance.CompositeView shared = new ViewProvenance.CompositeView(COMBINE, List.of(
                new ViewProvenance.Contribution(ContributionRole.BASE, inner),
                new ViewProvenance.Contribution(ContributionRole.OVERLAY, inner)), DONE);
        assertSame(inner, shared.contributions().get(0).inputProvenance());
        assertSame(inner, shared.contributions().get(1).inputProvenance());
    }

    @Test void finalContributionUsesDirectSourceAndFailedContributionCannotBeCompleted() {
        SourceAttempt baseSource = source(ProviderKind.BTF);
        SourceAttempt overlaySource = source(ProviderKind.SYMBOL);
        ViewProvenance.SingleSourcePath base = path(baseSource, baseSource);
        ViewProvenance.SingleSourcePath overlay = path(overlaySource, overlaySource);
        ViewProvenance.CompositeView composite = composite(base, overlay);
        EvidenceLocation.ViewAndLeaf finalValue = location(composite, overlaySource);
        assertSame(overlaySource, finalValue.source());
        assertEquals(24L, ((EvidenceLocation.ArtifactByteRange) finalValue.leafLocation())
                .offset().toBits());

        ProviderAttempt failedProvider = ObjectReferenceFixtures.provider(
                ProviderKind.SYMBOL, ProviderTerminalState.FAILED);
        SourceAttempt failedSource = ObjectReferenceFixtures.source(failedProvider, FactScope.kernelImage(),
                SourceState.READ_FAILED, SourceKind.SYSTEM_MAP, DetectedFormat.SYMBOL_TEXT);
        ViewProvenance.SingleSourcePath failed = new ViewProvenance.SingleSourcePath(
                failedSource, failedSource, List.of(), ViewTerminal.failed(new StableCode("fixture.failed")));
        assertThrows(ModelConstructionException.class, () -> new ViewProvenance.CompositeView(COMBINE, List.of(
                new ViewProvenance.Contribution(ContributionRole.BASE, base),
                new ViewProvenance.Contribution(ContributionRole.OVERLAY, failed)), DONE));
    }

    private static SourceAttempt source(ProviderKind kind) {
        ProviderAttempt provider = ObjectReferenceFixtures.provider(kind, ProviderTerminalState.COMPLETED);
        SourceKind sourceKind = kind == ProviderKind.BTF ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
        DetectedFormat format = kind == ProviderKind.BTF ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
        return ObjectReferenceFixtures.source(provider, FactScope.kernelImage(), SourceState.READY,
                sourceKind, format);
    }

    private static ViewProvenance.SingleSourcePath path(SourceAttempt root, SourceAttempt leaf) {
        return new ViewProvenance.SingleSourcePath(root, leaf, List.of(), DONE);
    }

    private static ViewProvenance.CompositeView composite(ViewProvenance first, ViewProvenance second) {
        return new ViewProvenance.CompositeView(COMBINE, List.of(
                new ViewProvenance.Contribution(ContributionRole.BASE, first),
                new ViewProvenance.Contribution(ContributionRole.OVERLAY, second)), DONE);
    }

    private static EvidenceLocation.ViewAndLeaf location(ViewProvenance provenance, SourceAttempt source) {
        return new EvidenceLocation.ViewAndLeaf(range(8), range(24), provenance, source);
    }

    private static EvidenceLocation.ArtifactByteRange range(long offset) {
        return new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(offset), UInt64.fromBits(4));
    }
}
