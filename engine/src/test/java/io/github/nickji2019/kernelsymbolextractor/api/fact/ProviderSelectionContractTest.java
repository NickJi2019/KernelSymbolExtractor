/*
 * Checks provider-selection normalization, immutability, and query identity.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises provider selection normalization and its effect on query identity. */
final class ProviderSelectionContractTest {
    /**
     * Checks empty provider selection means all providers and order or duplicates do not alter
     * identity.
     */
    @Test
    void emptySelectionMeansAllAndOrderAndDuplicatesDoNotChangeIdentity() {
        assertEquals(ProviderSelection.allApplicable(), ProviderSelection.of());
        for (ProviderKind kind : ProviderKind.values())
            assertTrue(ProviderSelection.of().allows(kind));
        var one = ProviderSelection.of(ProviderKind.BTF, ProviderKind.SYMBOL, ProviderKind.BTF);
        var two = ProviderSelection.of(ProviderKind.SYMBOL, ProviderKind.BTF);
        assertEquals(one, two);
        assertEquals(one.hashCode(), two.hashCode());
        assertFalse(one.allows(ProviderKind.STATIC_DATA));
    }

    /** Checks selection copies its input array and exposes an immutable set. */
    @Test
    void selectionSnapshotsItsArrayAndExposesAnImmutableSet() {
        ProviderKind[] kinds = {ProviderKind.BTF};
        var selection = ProviderSelection.of(kinds);
        kinds[0] = ProviderKind.SYMBOL;
        assertTrue(selection.allows(ProviderKind.BTF));
        assertFalse(selection.allows(ProviderKind.SYMBOL));
        assertThrows(
                UnsupportedOperationException.class,
                () -> selection.kinds().add(ProviderKind.SYMBOL));
        assertThrows(
                ModelConstructionException.class,
                () -> ProviderSelection.of((ProviderKind[]) null));
        assertThrows(
                ModelConstructionException.class,
                () -> ProviderSelection.of(ProviderKind.BTF, null));
    }

    /**
     * Checks provider selection participates in query identity and legacy construction means all
     * providers.
     */
    @Test
    void selectionIsPartOfQueryIdentityWhileLegacyConstructionDefaultsToAll() {
        var defaultQuery = FactQuery.typeSize("node");
        var legacy =
                new FactQuery.TypeSize(defaultQuery.scope(), "node", defaultQuery.verification());
        var restricted = FactQuery.typeSize("node", ProviderKind.BTF);
        assertEquals(defaultQuery, legacy);
        assertEquals(ProviderSelection.allApplicable(), legacy.providers());
        assertNotEquals(defaultQuery, restricted);
        assertEquals(restricted, FactQuery.typeSize("node", ProviderKind.BTF, ProviderKind.BTF));
        assertEquals(
                List.of(defaultQuery, restricted),
                new AnalysisRequest(List.of(defaultQuery, restricted)).queries());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactQuery.TypeSize(
                                defaultQuery.scope(), "node", defaultQuery.verification(), null));
    }

    /** Checks convenience query factories preserve the caller’s provider selection. */
    @Test
    void providerConvenienceFactoriesRetainTheirSelection() {
        List<FactQuery<?>> queries =
                List.of(
                        FactQuery.memberOffset("node", "length", ProviderKind.BTF),
                        FactQuery.typeSize("node", ProviderKind.BTF),
                        FactQuery.structLayout("node", ProviderKind.BTF),
                        FactQuery.enumValue("mode", "FAST", ProviderKind.BTF),
                        FactQuery.symbol("node", AddressSpace.STATIC_VIRTUAL, ProviderKind.BTF),
                        FactQuery.initializedObject("node", "node", ProviderKind.BTF));
        for (FactQuery<?> query : queries)
            assertEquals(
                    ProviderSelection.of(ProviderKind.BTF), query.providers(), query.toString());
    }
}
