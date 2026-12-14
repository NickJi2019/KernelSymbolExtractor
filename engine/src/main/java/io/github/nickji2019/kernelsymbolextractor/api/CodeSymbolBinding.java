package io.github.nickji2019.kernelsymbolextractor.api;

/** Caller supplied same-Image symbol-role assertion. */
public record CodeSymbolBinding(CodeMemberRelationId relationId, String role, String symbolName,
        UInt64 address, SymbolAddressCoordinate addressCoordinate, SymbolSource source,
        boolean sameImageAsserted) {
    public CodeSymbolBinding {
        ModelSupport.require(relationId, "relationId");
        ModelSupport.requireSymbolText(role, "role");
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(address, "address");
        ModelSupport.require(addressCoordinate, "addressCoordinate");
        ModelSupport.require(source, "source");
    }
}
