package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Declared object origin. A pointer load denotes a definition, never the static image's initial value. */
public sealed interface CodeRoot permits CodeRoot.Argument, CodeRoot.SystemRegister, CodeRoot.GlobalAddress, CodeRoot.PointerLoad {
    record Argument(int index) implements CodeRoot {
        public Argument { if (index < 0 || index > 7) invalid(); }
    }
    enum SystemRegister implements CodeRoot { SP_EL0 }
    record GlobalAddress(String symbol) implements CodeRoot {
        public GlobalAddress { ModelSupport.requireSymbolText(symbol, "globalSymbol"); }
    }
    record PointerLoad(CodeRoot parent, long byteDisplacement) implements CodeRoot {
        public PointerLoad {
            ModelSupport.require(parent, "parent");
            if (byteDisplacement < 0) invalid();
            int depth = 1;
            for (CodeRoot r = parent; r instanceof PointerLoad p; r = p.parent()) if (++depth > 8) invalid();
        }
    }
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "codeRoot");
    }
}
