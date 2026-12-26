/*
 * Summarizes a provider's kind, terminal state and optional failure reason.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Carries the terminal summary of one provider invocation.
 *
 * @param kind provider kind
 * @param terminal terminal state of the provider invocation
 * @param reason stable reason code for the provider terminal state
 */
public record ProviderSummary(
        ProviderKind kind, ProviderTerminalState terminal, StableCode reason) {
    /** Validates and stores provider completion and reason details. */
    public ProviderSummary {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(terminal, "terminal");
        ModelSupport.require(reason, "reason");
    }
}
