package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** One provider invocation; repeated kinds remain separate entries. */
public record ProviderReport(ProviderKind kind, ProviderTerminalState terminal,
        StableCode reasonCode, ExtractorBuildIdentity producer,
        List<ExtractionDiagnostic> diagnostics, List<SourceReport> sources) {
    public ProviderReport {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(terminal, "terminal");
        ModelSupport.require(reasonCode, "reasonCode");
        ModelSupport.require(producer, "producer");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        sources = ModelSupport.copyList(sources, "sources");
    }
}
