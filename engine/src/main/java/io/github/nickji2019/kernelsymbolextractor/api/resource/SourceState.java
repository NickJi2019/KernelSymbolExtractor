/*
 * Names the observable states reached while opening or reading a source.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

/** Result of converting or querying one source for its selected provider. */
public enum SourceState {
    /** The selected source was read and is ready for provider analysis. */
    READY,
    /** The source contains no BTF payload. */
    BTF_ABSENT,
    /** The source format is not supported by the selected provider. */
    FORMAT_UNSUPPORTED,
    /** The source artifact is structurally corrupt. */
    SOURCE_CORRUPT,
    /** The source's BTF data is corrupt. */
    BTF_CORRUPT,
    /** The source contains multiple ambiguous BTF payloads. */
    BTF_AMBIGUOUS,
    /** The artifact target does not match the requested kernel target. */
    TARGET_MISMATCH,
    /** The source was readable but contained no usable data. */
    EMPTY,
    /** Reading the source failed. */
    READ_FAILED,
    /** Processing stopped because a configured resource limit was exceeded. */
    LIMIT_EXCEEDED,
    /** The requested symbol was absent from the source. */
    SYMBOL_ABSENT,
    /** The source contained ambiguous matches for the requested symbol. */
    SYMBOL_AMBIGUOUS,
    /** Symbol data was present but redacted. */
    REDACTED,
    /** Access to the source was denied. */
    DENIED,
    /** The source was not opened during the attempt. */
    NOT_OPENED,
    /** The source produced partial data but did not reach a ready state. */
    PARTIAL
}
