/*
 * Filters symbols by category, name, address and related metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;
import java.util.Set;

/**
 * Optional proven category and optional exact text type letters.
 *
 * @param category symbol category
 * @param rawLetters raw symbol type letters accepted by the filter
 */
public record SymbolFilter(Optional<SymbolCategory> category, Optional<Set<Character>> rawLetters) {
    /** Validates and stores the selected symbol filter criteria. */
    public SymbolFilter {
        ModelSupport.require(category, "category");
        ModelSupport.require(rawLetters, "rawLetters");
        category.ifPresent(value -> ModelSupport.require(value, "category"));
        rawLetters =
                rawLetters.map(
                        values -> {
                            Set<Character> copy = Set.copyOf(values);
                            if (copy.isEmpty())
                                throw new ModelConstructionException(
                                        ModelConstructionException.Reason.INVALID_VALUE,
                                        "rawLetters");
                            return copy;
                        });
    }

    /**
     * Creates a filter that accepts symbols without additional criteria.
     *
     * @return filter accepting any symbol category and raw type
     */
    public static SymbolFilter any() {
        return new SymbolFilter(Optional.empty(), Optional.empty());
    }
}
