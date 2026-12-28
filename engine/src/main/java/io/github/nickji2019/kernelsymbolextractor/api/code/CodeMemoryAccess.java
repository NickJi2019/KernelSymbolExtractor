package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * An access family identified by its explicit address pattern and exact byte width.
 * Reads are matched afresh at each access; this does not bind a persistent region or value.
 * @param address explicit U64 address pattern without offset variables or captures
 * @param byteSize exact access width, from 1 through 16384 bytes
 * @since 1.1.0
 */
public record CodeMemoryAccess(CodeExpression address, int byteSize) {
    /** Validates the declared range or access; does not infer memory ownership. */
    public CodeMemoryAccess {
        ModelSupport.require(address, "address");
        if (address.width() != ScalarWidth.U64 || byteSize < 1 || byteSize > 16384
                || !CodeExpression.variables(address).isEmpty()
                || !CodeExpression.captures(address).isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memoryAccess");
    }
}
