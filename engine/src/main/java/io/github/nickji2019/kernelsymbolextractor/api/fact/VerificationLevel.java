/*
 * Names the strength of independent evidence supporting a fact value.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Enumerates the available verification levels from none through independent evidence. */
public enum VerificationLevel {
    /** Evidence in one independent group meets the requested verification level. */
    SINGLE_SOURCE,
    /** Independent evidence from multiple recipes in one family meets the requested level. */
    SAME_METHOD,
    /** Evidence from distinct families meets the requested verification level. */
    CROSS_METHOD
}
