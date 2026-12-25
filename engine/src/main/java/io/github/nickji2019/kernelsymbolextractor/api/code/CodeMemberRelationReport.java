package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import java.util.HashSet;
import java.util.List;

/**
 * Immutable terminal report for one prepared Image query. Every usable relation must carry this
 * report's {@code textImageOffset}, and every observation in that relation must carry this
 * report's {@code resourceOrigin}. The origin's source length is provenance, not an effective
 * prepared-Image bound.
 *
 * @param resourceOrigin prepared Image provenance shared by every usable observation
 * @param textImageOffset query mapping anchor shared by every usable relation
 * @param terminal aggregate terminal state
 * @param relations immutable per-relation results
 */
public record CodeMemberRelationReport(ResourceOrigin resourceOrigin, UInt64 textImageOffset,
        CodeRelationTerminal terminal, List<CodeMemberRelationResult> relations) {
    public CodeMemberRelationReport {
        ModelSupport.require(resourceOrigin, "resourceOrigin");
        ModelSupport.require(textImageOffset, "textImageOffset");
        ModelSupport.require(terminal, "terminal");
        relations = ModelSupport.copyList(relations, "relations");
        HashSet<CodeMemberRelationId> ids = new HashSet<>();
        for (CodeMemberRelationResult relation : relations) {
            if (!ids.add(relation.id()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "duplicateRelation");
            if (relation.usable()) {
                if (relation.textImageOffsetEvidence().isEmpty()
                        || !relation.textImageOffsetEvidence().get().equals(textImageOffset))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE,
                            "usableRelationTextImageOffsetEvidence");
                for (CodeAccessObservation observation
                        : relation.candidates().get(0).observations())
                    if (!observation.resourceOrigin().equals(resourceOrigin))
                        throw new ModelConstructionException(
                                ModelConstructionException.Reason.INVALID_VALUE,
                                "usableRelationResourceOrigin");
            }
        }
    }
}
