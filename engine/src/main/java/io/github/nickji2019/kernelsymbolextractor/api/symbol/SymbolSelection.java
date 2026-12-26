package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * A bounded-memory selection over source symbol records.
 */
public sealed interface SymbolSelection permits SymbolSelection.ExactName,
        SymbolSelection.AllFragments, SymbolSelection.Neighbor {
    SymbolFilter filter();

    record ExactName(String name, SymbolFilter filter) implements SymbolSelection {
        public ExactName {
            ModelSupport.requireSymbolText(name, "name");
            ModelSupport.require(filter, "filter");
        }
    }

    record AllFragments(List<String> fragments, SymbolFilter filter) implements SymbolSelection {
        public AllFragments {
            fragments = ModelSupport.copyList(fragments, "fragments");
            if (fragments.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "fragments");
            fragments.forEach(fragment -> ModelSupport.requireSymbolText(fragment, "fragments"));
            ModelSupport.require(filter, "filter");
        }
    }

    record Neighbor(UInt64 target, AddressSpace space, SymbolNeighborDirection direction,
                    SymbolFilter filter) implements SymbolSelection {
        public Neighbor {
            ModelSupport.require(target, "target");
            ModelSupport.require(space, "space");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
        }
    }
}
