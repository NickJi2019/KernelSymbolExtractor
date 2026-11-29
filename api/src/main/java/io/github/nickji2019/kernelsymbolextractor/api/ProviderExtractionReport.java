package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Exactly one provider invocation; only these reports may enter merge. */
public sealed interface ProviderExtractionReport extends ExtractionReport, CandidateFactReport
        permits BtfReport, SymbolReport, StaticDataReport {
    ProviderReport provider();
    @Override default List<ProviderReport> providers() { return List.of(provider()); }
}
