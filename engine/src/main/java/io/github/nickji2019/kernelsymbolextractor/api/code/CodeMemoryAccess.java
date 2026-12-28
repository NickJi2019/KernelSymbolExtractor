package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * An access family identified by its explicit address pattern and exact byte width.
 * Reads are matched afresh at each access; this does not bind a persistent region or value.
 */
public record CodeMemoryAccess(CodeExpression address, int byteSize) {
    public CodeMemoryAccess {
        ModelSupport.require(address, "address");
        if (address.width() != ScalarWidth.U64 || byteSize < 1 || byteSize > 16384
                || !CodeExpression.variables(address).isEmpty()
                || !CodeExpression.captures(address).isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memoryAccess");
    }
}
