package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

/**
 * Unchecked adapter for hard preparation, analysis, or cleanup failures in direct extraction.
 */
public final class KernelExtractionException extends RuntimeException {
    private final KernelExtractionPhase phase;
    private final KernelExtractionTerminalKind terminalKind;
    private final String code;
    private final String detailCode;
    private final String stage;

    public KernelExtractionException(KernelExtractionPhase phase,
                                     KernelExtractionTerminalKind terminalKind, String code, String detailCode,
                                     String stage, Throwable cause) {
        super(Objects.requireNonNull(detailCode, "detailCode"), cause);
        this.phase = Objects.requireNonNull(phase, "phase");
        this.terminalKind = Objects.requireNonNull(terminalKind, "terminalKind");
        this.code = Objects.requireNonNull(code, "code");
        this.detailCode = detailCode;
        this.stage = Objects.requireNonNull(stage, "stage");
    }

    public KernelExtractionPhase phase() {
        return phase;
    }

    public KernelExtractionTerminalKind terminalKind() {
        return terminalKind;
    }

    public String code() {
        return code;
    }

    public String detailCode() {
        return detailCode;
    }

    public String stage() {
        return stage;
    }
}
