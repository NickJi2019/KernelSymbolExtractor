package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

public record CodeCallArgumentSite(String callerSymbol, String targetSymbol, UInt64 callPc, UInt64 targetPc,
        CodeCallArgumentRegister argumentRegister, CodeCallArgumentSiteState state,
        List<CodeCallArgumentCandidate> candidates, List<CodeCallArgumentDiagnostic> frontiers) {
    public CodeCallArgumentSite {
        ModelSupport.requireSymbolText(callerSymbol, "callerSymbol"); ModelSupport.requireSymbolText(targetSymbol, "targetSymbol");
        ModelSupport.require(callPc, "callPc"); ModelSupport.require(targetPc, "targetPc");
        ModelSupport.require(argumentRegister, "argumentRegister"); ModelSupport.require(state, "state");
        candidates = ModelSupport.copyList(candidates, "candidates"); frontiers = ModelSupport.copyList(frontiers, "frontiers");
        if (candidates.size() > 1) throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "candidateCount");
        if (frontiers.stream().noneMatch(frontier -> frontier.reasonCode().equals("all_paths_unproved")))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "allPathsFrontier");
    }
}
