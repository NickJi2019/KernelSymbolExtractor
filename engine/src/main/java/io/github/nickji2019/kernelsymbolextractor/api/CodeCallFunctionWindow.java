package io.github.nickji2019.kernelsymbolextractor.api;

public record CodeCallFunctionWindow(String symbolName, UInt64 startAddress,
        UInt64 endAddressExclusive, SymbolAddressCoordinate addressCoordinate) {
    public CodeCallFunctionWindow {
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(startAddress, "startAddress");
        ModelSupport.require(endAddressExclusive, "endAddressExclusive");
        ModelSupport.require(addressCoordinate, "addressCoordinate");
        long length = endAddressExclusive.toBits() - startAddress.toBits();
        if (endAddressExclusive.compareTo(startAddress) <= 0 || (startAddress.toBits() & 3L) != 0
                || (endAddressExclusive.toBits() & 3L) != 0 || Long.compareUnsigned(length, Long.MAX_VALUE) > 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "functionWindow");
    }
}
