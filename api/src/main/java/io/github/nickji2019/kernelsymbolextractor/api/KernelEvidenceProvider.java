package io.github.nickji2019.kernelsymbolextractor.api;

/** One blocking provider call over caller-owned Java inputs. */
public interface KernelEvidenceProvider<I> {
    ProviderKind kind();
    ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, I input);
}
