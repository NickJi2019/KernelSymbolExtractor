/*
 * Represents a terminal extraction error with phase, kind, stable codes, stage, and optional
 * cause.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

/** Unchecked terminal adapter for rejected or failed direct extraction calls. */
public final class KernelExtractionException extends RuntimeException {
    /** Phase in which the direct call terminated. */
    private final KernelExtractionPhase phase;

    /** Distinguishes the terminal outcomes exposed by the direct API. */
    private final KernelExtractionTerminalKind terminalKind;

    /** Stable category of the extraction failure. */
    private final String code;

    /** More specific diagnostic within the failure category. */
    private final String detailCode;

    /** Stage reported by the underlying outcome. */
    private final String stage;

    /**
     * Creates an exception describing the extraction terminal state and its diagnostic codes.
     *
     * @param phase extraction phase
     * @param terminalKind terminal outcome kind
     * @param code stable code
     * @param detailCode stable detail code
     * @param stage failure stage
     * @param cause underlying cause
     */
    public KernelExtractionException(
            KernelExtractionPhase phase,
            KernelExtractionTerminalKind terminalKind,
            String code,
            String detailCode,
            String stage,
            Throwable cause) {
        super(Objects.requireNonNull(detailCode, "detailCode"), cause);
        this.phase = Objects.requireNonNull(phase, "phase");
        this.terminalKind = Objects.requireNonNull(terminalKind, "terminalKind");
        this.code = Objects.requireNonNull(code, "code");
        this.detailCode = detailCode;
        this.stage = Objects.requireNonNull(stage, "stage");
    }

    /**
     * Returns the extraction phase associated with this exception.
     *
     * @return extraction phase associated with the exception
     */
    public KernelExtractionPhase phase() {
        return phase;
    }

    /**
     * Returns the terminal category of the failed extraction.
     *
     * @return terminal outcome category
     */
    public KernelExtractionTerminalKind terminalKind() {
        return terminalKind;
    }

    /**
     * Returns the stable primary error code.
     *
     * @return stable failure code
     */
    public String code() {
        return code;
    }

    /**
     * Returns the stable detail code refining the primary error.
     *
     * @return specific stable failure code
     */
    public String detailCode() {
        return detailCode;
    }

    /**
     * Returns the stage identifier associated with the failure.
     *
     * @return failure stage
     */
    public String stage() {
        return stage;
    }
}
