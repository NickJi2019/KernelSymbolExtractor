package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

public record CodeMemberRelationResult(CodeMemberRelationId id, CodeRelationStatus status,
        List<CodeMemberRelationCandidate> candidates, List<CodeRelationDiagnostic> diagnostics,
        boolean usable) {
    public CodeMemberRelationResult {
        ModelSupport.require(id, "id");
        ModelSupport.require(status, "status");
        candidates = ModelSupport.copyList(candidates, "candidates");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        if (usable) {
            if (status != CodeRelationStatus.MATCH || candidates.size() != 1)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelation");
            CodeMemberRelationCandidate candidate = candidates.get(0);
            CodeNumericProof proof = candidate.numericProof();
            if (!proof.taskBaseProven() || !proof.displacementConsistent() ||
                    !proof.rangeComplete() || !proof.cfgComplete() ||
                    proof.corroboratingSites().isEmpty() || candidate.observations().isEmpty())
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelationProof");
        }
    }
}
