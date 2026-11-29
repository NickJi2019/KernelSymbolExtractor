package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** One typed, blocking built-in provider invocation owned by a recognizer call. */
public sealed interface RecognitionCall permits RecognitionCall.Btf, RecognitionCall.Symbols {
    ProviderKind kind();

    static Btf btf(List<BtfMaterial> materials) { return new Btf(materials); }
    static Symbols symbols(SymbolInput input) { return new Symbols(input); }

    record Btf(List<BtfMaterial> materials) implements RecognitionCall {
        public Btf { materials = ModelSupport.copyList(materials, "materials"); }
        @Override public ProviderKind kind() { return ProviderKind.BTF; }
    }
    record Symbols(SymbolInput input) implements RecognitionCall {
        public Symbols { ModelSupport.require(input, "input"); }
        @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
    }

}
