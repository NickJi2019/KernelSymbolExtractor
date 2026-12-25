package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;

/** Caller supplied half-open function bound; the bound alone does not prove termination. */
public record CodeFunctionWindow(CodeMemberRelationId relationId, String symbolName,
        UInt64 startAddress, UInt64 endAddressExclusive, SymbolAddressCoordinate addressCoordinate) {
    public CodeFunctionWindow {
        ModelSupport.require(relationId, "relationId");
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(startAddress, "startAddress");
        ModelSupport.require(endAddressExclusive, "endAddressExclusive");
        ModelSupport.require(addressCoordinate, "addressCoordinate");
        long length = endAddressExclusive.toBits() - startAddress.toBits();
        if (endAddressExclusive.compareTo(startAddress) <= 0 || (startAddress.toBits() & 3L) != 0
                || (endAddressExclusive.toBits() & 3L) != 0
                || Long.compareUnsigned(length, Long.MAX_VALUE) > 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "functionWindow");
    }
}
