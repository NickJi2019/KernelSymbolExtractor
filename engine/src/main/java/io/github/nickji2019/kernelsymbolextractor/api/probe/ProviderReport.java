/*
 * Combines a provider kind, terminal state and per-source extraction observations.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ExtractionDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * One provider invocation; repeated kinds remain separate entries.
 *
 * @param kind provider kind
 * @param terminal terminal state of the provider invocation
 * @param reasonCode stable explanation code
 * @param producer extractor build that produced the report
 * @param diagnostics extraction diagnostics
 * @param sources source reports included in the provider report
 */
public record ProviderReport(
        ProviderKind kind,
        ProviderTerminalState terminal,
        StableCode reasonCode,
        ExtractorBuildIdentity producer,
        List<ExtractionDiagnostic> diagnostics,
        List<SourceReport> sources) {
    /** Validates and stores the provider's source reports and terminal outcome. */
    public ProviderReport {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(terminal, "terminal");
        ModelSupport.require(reasonCode, "reasonCode");
        ModelSupport.require(producer, "producer");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        sources = ModelSupport.copyList(sources, "sources");
    }
}
