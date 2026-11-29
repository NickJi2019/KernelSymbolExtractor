package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Shared producer and provider evidence of a completed library report. */
public interface KernelReport {
    ExtractorBuildIdentity producer();
    List<ProviderReport> providers();
}
