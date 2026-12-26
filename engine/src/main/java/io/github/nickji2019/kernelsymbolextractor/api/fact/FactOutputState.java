package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Output selection state. The underlying FactState remains unchanged. */
public enum FactOutputState {
    VALUE, CONFLICT, CONFLICT_WITH_USABLE_VALUE, NO_CANDIDATE, UNSUPPORTED, FAILED, INVALID, PARTIAL;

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
