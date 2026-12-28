package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/**
 * A caller-selected execution domain, not an inferred memory ownership fact.
 * The finite interval is valid and exclusively owned throughout the root invocation and its
 * interpreted callees, without asynchronous modification. Declared regions and the ordinary
 * stack are disjoint. Other pointer expressions are not assumed disjoint.
 * No initial contents are declared; writes through unknown aliases invalidate retained contents.
 *
 * @param entryRegister AArch64 general register index 0 through 29 at root-function entry
 * @param byteOffset signed start displacement from the entry register value
 * @param byteSize interval length, from 1 through 16384 bytes
 * @since 1.1.0
 */
public record CodePrivateRegion(int entryRegister, long byteOffset, int byteSize) {
    /** Validates the declared range or access; does not infer memory ownership. */
    public CodePrivateRegion {
        if (entryRegister < 0 || entryRegister > 29 || byteSize < 1 || byteSize > 16384
                || byteOffset > Long.MAX_VALUE - byteSize)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "privateRegion");
    }
}
