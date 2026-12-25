package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;

public record CodeCallSymbolBinding(String role, String symbolName, UInt64 address,
        SymbolAddressCoordinate addressCoordinate, SymbolSource source, boolean sameImageAsserted) {
    public CodeCallSymbolBinding {
        ModelSupport.requireSymbolText(role, "role");
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(address, "address");
        ModelSupport.require(addressCoordinate, "addressCoordinate");
        ModelSupport.require(source, "source");
    }
}
