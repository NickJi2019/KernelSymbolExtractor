package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.HashSet;
import java.util.List;

public record CodeCallArgumentQuery(UInt64 textImageOffset, List<CodeCallSymbolBinding> symbolBindings,
        List<CodeCallFunctionWindow> functionWindows, String sameImageAssertion, String callerSymbol,
        String targetSymbol, CodeCallArgumentRegister argumentRegister) {
    public CodeCallArgumentQuery {
        ModelSupport.require(textImageOffset, "textImageOffset");
        if ((textImageOffset.toBits() & 3L) != 0L) throw invalid("textImageOffset");
        symbolBindings = ModelSupport.copyList(symbolBindings, "symbolBindings");
        functionWindows = ModelSupport.copyList(functionWindows, "functionWindows");
        ModelSupport.requireSymbolText(sameImageAssertion, "sameImageAssertion");
        ModelSupport.requireSymbolText(callerSymbol, "callerSymbol");
        ModelSupport.requireSymbolText(targetSymbol, "targetSymbol");
        ModelSupport.require(argumentRegister, "argumentRegister");
        HashSet<String> roles = new HashSet<>();
        for (CodeCallSymbolBinding binding : symbolBindings)
            if (!roles.add(binding.role())) throw invalid("duplicateRole");
        HashSet<String> windows = new HashSet<>();
        for (CodeCallFunctionWindow window : functionWindows)
            if (!windows.add(window.symbolName())) throw invalid("duplicateWindow");
    }
    private static ModelConstructionException invalid(String field) {
        return new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
