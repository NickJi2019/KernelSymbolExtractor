package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Bounded, typed diagnostic without source contents or user paths.
 */
public record ExtractionDiagnostic(DiagnosticSeverity severity, StableCode code,
                                   String factKey, ProviderKind providerKind, StableCode detailCode) {
    public ExtractionDiagnostic {
        ModelSupport.require(severity, "severity");
        ModelSupport.require(code, "code");
        if (factKey != null) ModelSupport.requireFactKey(factKey, "factKey");
        ModelSupport.require(detailCode, "detailCode");
    }
}
