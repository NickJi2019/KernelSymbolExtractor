package io.github.nickji2019.kernelsymbolextractor.api;

/** One blocking provider call. Each implementation fixes its own Java input type. */
public interface LegacyKernelEvidenceProvider<I, R extends ProviderExtractionReport> {
    /** Returns only after this call and all resources it owns have finished. */
    ExtractionOutcome<R> extract(ExtractionRequestSet request, I input);
}
