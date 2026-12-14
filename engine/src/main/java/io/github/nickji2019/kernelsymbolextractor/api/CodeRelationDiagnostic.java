package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** Stable diagnostic with optional Image-local instruction reference. */
public record CodeRelationDiagnostic(StableCode code, String message, String sourceReference,
        UInt64 textRelativePc, Integer encodedWordLe) {
    public CodeRelationDiagnostic {
        ModelSupport.require(code, "code");
        ModelSupport.requireSymbolText(message, "message");
        if (textRelativePc != null && (textRelativePc.toBits() & 3L) != 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "textRelativePc");
        if (encodedWordLe != null && textRelativePc == null)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "diagnosticWordReference");
    }
}
