package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** A finite host and explicitly admitted local callees; not a declaration of inline history. */
public record CodeScope(String function, List<String> callees) {
    public CodeScope(String function) { this(function, List.of()); }
    public CodeScope {
        ModelSupport.requireSymbolText(function, "function");
        callees = ModelSupport.copyList(callees, "callees");
        if (callees.size() > 16 || callees.stream().distinct().count() != callees.size())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "callees");
        for (String callee : callees) ModelSupport.requireSymbolText(callee, "callee");
    }
}
