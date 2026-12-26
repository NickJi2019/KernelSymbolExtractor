/*
 * Selects which witnesses are retained in a code result.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/**
 * References all witnesses for one candidate value in its complete observation.
 *
 * @param witnessIndexes indexes of selected witnesses
 */
public record CodeWitnessSelection(List<Integer> witnessIndexes) {
    /** Requires a valid witness-selection policy. */
    public CodeWitnessSelection {
        witnessIndexes = ModelSupport.copyList(witnessIndexes, "witnessIndexes");
        if (witnessIndexes.isEmpty() || witnessIndexes.size() > 128) invalid();
        int previous = -1;
        for (int index : witnessIndexes) {
            if (index <= previous || index >= 128) invalid();
            previous = index;
        }
    }

    /** Throws the standard invalid-selection construction exception. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "codeSelection");
    }
}
