/*
 * Defines an input byte range associated with an observed damage condition.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A half-open range within an input artifact, paired with its evidence location.
 *
 * @param logicalRange logical range
 * @param sourceLocation source location
 */
public record DamageRange(CheckedInterval logicalRange, EvidenceLocation sourceLocation) {
    /** Requires a valid nonnegative offset and length without unsigned overflow. */
    public DamageRange {
        ModelSupport.require(logicalRange, "logicalRange");
        ModelSupport.require(sourceLocation, "sourceLocation");
    }
}
