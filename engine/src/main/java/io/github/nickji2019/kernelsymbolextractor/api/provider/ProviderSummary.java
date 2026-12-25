package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

public record ProviderSummary(ProviderKind kind, ProviderTerminalState terminal, StableCode reason) {
    public ProviderSummary {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(terminal, "terminal");
        ModelSupport.require(reason, "reason");
    }
}
