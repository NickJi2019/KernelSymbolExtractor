package io.github.nickji2019.kernelsymbolextractor.api.resource;


/**
 * Result of converting or querying one source for its selected provider.
 */
public enum SourceState {
    READY, BTF_ABSENT, FORMAT_UNSUPPORTED, SOURCE_CORRUPT, BTF_CORRUPT,
    BTF_AMBIGUOUS, TARGET_MISMATCH, EMPTY, READ_FAILED, LIMIT_EXCEEDED,
    SYMBOL_ABSENT, SYMBOL_AMBIGUOUS, REDACTED, DENIED, NOT_OPENED, PARTIAL
}
