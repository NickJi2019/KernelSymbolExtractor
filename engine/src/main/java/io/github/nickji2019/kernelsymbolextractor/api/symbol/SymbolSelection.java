/*
 * Describes a symbol selection by exact name, fragments or nearest address.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** A bounded-memory selection over source symbol records. */
public sealed interface SymbolSelection
        permits SymbolSelection.ExactName, SymbolSelection.AllFragments, SymbolSelection.Neighbor {
    /**
     * Returns the filter applied to the symbol selection.
     *
     * @return symbol filter
     */
    SymbolFilter filter();

    /**
     * Selects the symbol with an exact name that passes the supplied filter.
     *
     * @param name symbol or member name
     * @param filter symbol filter to apply
     */
    record ExactName(String name, SymbolFilter filter) implements SymbolSelection {
        /** Validates and stores an exact symbol name and filter. */
        public ExactName {
            ModelSupport.requireSymbolText(name, "name");
            ModelSupport.require(filter, "filter");
        }
    }

    /**
     * Selects symbols whose names contain all requested fragments and pass a filter.
     *
     * @param fragments symbol name fragments to match
     * @param filter symbol filter to apply
     */
    record AllFragments(List<String> fragments, SymbolFilter filter) implements SymbolSelection {
        /** Validates and stores nonempty name fragments and their filter. */
        public AllFragments {
            fragments = ModelSupport.copyList(fragments, "fragments");
            if (fragments.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "fragments");
            fragments.forEach(fragment -> ModelSupport.requireSymbolText(fragment, "fragments"));
            ModelSupport.require(filter, "filter");
        }
    }

    /**
     * Selects a neighboring symbol in the requested address space and direction.
     *
     * @param target address from which to search for a neighboring symbol
     * @param space address space of the target
     * @param direction direction in which to find a neighboring symbol
     * @param filter symbol filter to apply
     */
    record Neighbor(
            UInt64 target,
            AddressSpace space,
            SymbolNeighborDirection direction,
            SymbolFilter filter)
            implements SymbolSelection {
        /** Validates and stores the target address, space, direction and filter. */
        public Neighbor {
            ModelSupport.require(target, "target");
            ModelSupport.require(space, "space");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
        }
    }
}
