package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

public record CodeMemberRelationCandidate(String memberLabel, UInt64 byteOffset,
        CodeAccessShape accessShape, CodeNumericProof numericProof,
        CodeSemanticConfidence semanticConfidence, CodeRelationVerification verification,
        List<CodeAccessObservation> observations) {
    public CodeMemberRelationCandidate {
        ModelSupport.requireSymbolText(memberLabel, "memberLabel");
        ModelSupport.require(byteOffset, "byteOffset");
        ModelSupport.require(accessShape, "accessShape");
        ModelSupport.require(numericProof, "numericProof");
        ModelSupport.require(semanticConfidence, "semanticConfidence");
        ModelSupport.require(verification, "verification");
        observations = ModelSupport.copyList(observations, "observations");
    }
}
