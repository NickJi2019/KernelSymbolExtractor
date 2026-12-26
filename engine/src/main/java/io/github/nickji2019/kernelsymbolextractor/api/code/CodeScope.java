/*
 * Defines the function root and bounded callee set in which a code relation is evaluated.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/**
 * A finite host and explicitly admitted local callees; not a declaration of inline history.
 *
 * @param function function name
 * @param callees callee names
 */
public record CodeScope(String function, List<String> callees) {
    /**
     * Creates a scope containing only the named function.
     *
     * @param function function name
     */
    public CodeScope(String function) {
        this(function, List.of());
    }

    /** Validates the function name and each declared callee. */
    public CodeScope {
        ModelSupport.requireSymbolText(function, "function");
        callees = ModelSupport.copyList(callees, "callees");
        if (callees.size() > 16 || callees.stream().distinct().count() != callees.size())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "callees");
        for (String callee : callees) ModelSupport.requireSymbolText(callee, "callee");
    }
}
