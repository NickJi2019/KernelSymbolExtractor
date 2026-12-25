package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/**
 * Immutable Image-derived candidate for one requested relation.
 * A PID or TGID candidate owns the byte offset named by its first observation and includes the
 * peer packed source as its second observation. The peer is corroboration, not a second candidate.
 * Ordered instruction chains expose selected bounded sites only; the producer owns CFG, path,
 * uniqueness, budget, and dataflow completeness and callers cannot reconstruct those gates from
 * this DTO alone.
 */
public record CodeMemberRelationCandidate(String memberLabel, UInt64 byteOffset,
        CodeAccessShape accessShape, CodeNumericProof numericProof,
        CodeSemanticConfidence semanticConfidence, CodeRelationVerification verification,
        List<CodeAccessObservation> observations, List<CodeRelationSymbolEvidence> symbolEvidence) {
    public CodeMemberRelationCandidate(String memberLabel, UInt64 byteOffset,
            CodeAccessShape accessShape, CodeNumericProof numericProof,
            CodeSemanticConfidence semanticConfidence, CodeRelationVerification verification,
            List<CodeAccessObservation> observations) {
        this(memberLabel, byteOffset, accessShape, numericProof, semanticConfidence, verification,
                observations, List.of());
    }

    public CodeMemberRelationCandidate {
        ModelSupport.requireSymbolText(memberLabel, "memberLabel");
        ModelSupport.require(byteOffset, "byteOffset");
        ModelSupport.require(accessShape, "accessShape");
        ModelSupport.require(numericProof, "numericProof");
        ModelSupport.require(semanticConfidence, "semanticConfidence");
        ModelSupport.require(verification, "verification");
        observations = ModelSupport.copyList(observations, "observations");
        symbolEvidence = ModelSupport.copyList(symbolEvidence, "symbolEvidence");
        for (CodeRelationSymbolEvidence left : symbolEvidence)
            for (CodeRelationSymbolEvidence right : symbolEvidence)
                if (left.role() == right.role()
                        && (!left.textRelativePc().equals(right.textRelativePc())
                        || !left.imageOffset().equals(right.imageOffset())))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE,
                            "conflictingSymbolEvidence");
    }
}
