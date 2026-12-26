package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Immutable identity node for one provider invocation.
 */
public record ProviderAttempt(ProviderKind kind, ProviderTerminalState terminal, StableCode reason,
                              ExtractorBuildIdentity producer, List<ExtractionDiagnostic> diagnostics) {
    public ProviderAttempt(ProviderKind kind, ProviderTerminalState terminal, StableCode reason,
                           ExtractorBuildIdentity producer, List<ExtractionDiagnostic> diagnostics) {
        this.kind = ModelSupport.require(kind, "kind");
        this.terminal = ModelSupport.require(terminal, "terminal");
        this.reason = ModelSupport.require(reason, "reason");
        this.producer = ModelSupport.require(producer, "producer");
        this.diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
    }
}
