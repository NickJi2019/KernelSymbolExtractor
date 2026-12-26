/*
 * Names the result states for a recovery attempt.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Parser-established recovery certainty within one damaged BTF occurrence. */
public enum RecoveryStatus {
    /** The parser established that recovery is unique within this damaged occurrence. */
    UNIQUE_WITHIN_OCCURRENCE,
    /** The parser could not establish uniqueness within the damaged occurrence. */
    UNIQUENESS_UNRESOLVED
}
