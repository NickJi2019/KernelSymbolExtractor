package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.HashSet;
import java.util.List;

public record CodeMemberRelationReport(ResourceOrigin resourceOrigin, UInt64 textImageOffset,
        CodeRelationTerminal terminal, List<CodeMemberRelationResult> relations) {
    public CodeMemberRelationReport {
        ModelSupport.require(resourceOrigin, "resourceOrigin");
        ModelSupport.require(textImageOffset, "textImageOffset");
        ModelSupport.require(terminal, "terminal");
        relations = ModelSupport.copyList(relations, "relations");
        HashSet<CodeMemberRelationId> ids = new HashSet<>();
        for (CodeMemberRelationResult relation : relations)
            if (!ids.add(relation.id()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "duplicateRelation");
    }
}
