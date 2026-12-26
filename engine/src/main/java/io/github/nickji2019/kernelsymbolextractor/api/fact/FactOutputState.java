/*
 * Separates a fact's public output state from its underlying candidate state.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Output selection state. The underlying FactState remains unchanged. */
public enum FactOutputState {
    /** A usable value was selected for output. */
    VALUE,
    /** Conflicting candidates prevent a single value from being selected. */
    CONFLICT,
    /** Conflicting candidates exist, but a usable value was selected under the output policy. */
    CONFLICT_WITH_USABLE_VALUE,
    /** No candidate value is available for output. */
    NO_CANDIDATE,
    /** No provider supports the requested fact. */
    UNSUPPORTED,
    /** Extraction of the requested fact failed. */
    FAILED,
    /** Invalid evidence prevents the result from being treated as usable. */
    INVALID,
    /** Some evidence is available, but the fact result is incomplete. */
    PARTIAL;

    /**
     * Maps a fact result state to its corresponding output state.
     *
     * @param state fact state
     * @return output state corresponding to the fact state
     */
    public static FactOutputState from(FactState state) {
        return switch (state) {
            case VALUE -> VALUE;
            case CONFLICT -> CONFLICT;
            case NO_CANDIDATE -> NO_CANDIDATE;
            case UNSUPPORTED -> UNSUPPORTED;
            case FAILED -> FAILED;
            case INVALID -> INVALID;
            case PARTIAL -> PARTIAL;
        };
    }
}
