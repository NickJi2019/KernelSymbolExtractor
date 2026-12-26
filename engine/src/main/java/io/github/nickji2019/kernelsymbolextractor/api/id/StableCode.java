/*
 * Provides a validated identifier for machine-readable diagnostics and reasons.
 */

package io.github.nickji2019.kernelsymbolextractor.api.id;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/**
 * Stores a stable code string used in reports and model values.
 *
 * @param value stable code string
 */
public record StableCode(String value) {
    /** Validates and stores a nonblank stable code value. */
    public StableCode {
        if (value == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "value");
    }

    /**
     * Compares stable codes by their string value.
     *
     * @param other object to compare with this stable code
     * @return whether the supplied object is equal to this stable code
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof StableCode that && value.equals(that.value);
    }

    /**
     * Returns the underlying code string.
     *
     * @return hash code for this stable code
     */
    @Override
    public String toString() {
        return value;
    }
}
