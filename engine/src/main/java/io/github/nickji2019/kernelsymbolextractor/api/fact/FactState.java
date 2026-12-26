/*
 * Names the outcome states of a fact query.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Enumerates the available, conflicting, missing, invalid, and unsupported fact states. */
public enum FactState {
    /** Candidates agree on a value that satisfies the query's verification policy. */
    VALUE,
    /** Candidates contain different values and form a conflict. */
    CONFLICT,
    /** No candidate was produced for the query. */
    NO_CANDIDATE,
    /** No participating provider supports the query. */
    UNSUPPORTED,
    /** An attempt to evaluate the query failed. */
    FAILED,
    /** The result or its evidence violates the fact contract. */
    INVALID,
    /** The result has candidate evidence but does not reach a complete terminal state. */
    PARTIAL
}
