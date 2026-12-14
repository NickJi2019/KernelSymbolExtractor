package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

public record ProviderSummary(ProviderKind kind, ProviderTerminalState terminal, StableCode reason) {
    public ProviderSummary {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(terminal, "terminal");
        ModelSupport.require(reason, "reason");
    }
}
