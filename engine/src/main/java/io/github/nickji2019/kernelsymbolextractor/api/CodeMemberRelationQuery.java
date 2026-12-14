package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Immutable bounded request for Image-local task-member relations. */
public record CodeMemberRelationQuery(UInt64 textImageOffset,
        Set<CodeMemberRelationId> relationIds, List<CodeSymbolBinding> symbolBindings,
        List<CodeFunctionWindow> functionWindows, String sameImageAssertion) {
    public CodeMemberRelationQuery {
        ModelSupport.require(textImageOffset, "textImageOffset");
        if ((textImageOffset.toBits() & 3L) != 0L)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "textImageOffset");
        Set<CodeMemberRelationId> requested = ModelSupport.require(relationIds, "relationIds");
        HashSet<CodeMemberRelationId> copy = new HashSet<>();
        for (CodeMemberRelationId id : requested) {
            if (id == null) throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_ELEMENT, "relationIds");
            copy.add(id);
        }
        relationIds = Collections.unmodifiableSet(copy);
        symbolBindings = ModelSupport.copyList(symbolBindings, "symbolBindings");
        functionWindows = ModelSupport.copyList(functionWindows, "functionWindows");
    }
}
