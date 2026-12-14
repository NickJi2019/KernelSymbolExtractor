package io.github.nickji2019.kernelsymbolextractor.api;

public record CodeCallArgumentDiagnostic(String reasonCode, UInt64 pc, String detail) {
    public CodeCallArgumentDiagnostic {
        ModelSupport.requireSymbolText(reasonCode, "reasonCode");
        if (detail == null) throw new ModelConstructionException(ModelConstructionException.Reason.NULL_FIELD, "detail");
    }
}
