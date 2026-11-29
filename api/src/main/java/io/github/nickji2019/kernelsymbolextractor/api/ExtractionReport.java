package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Immutable result of extraction or caller-selected reconciliation. */
public sealed interface ExtractionReport extends KernelReport permits ProviderExtractionReport, MergedReport {
    ExtractionRequestSet request();
    ExtractorBuildIdentity producer();
    List<ProviderReport> providers();
}
