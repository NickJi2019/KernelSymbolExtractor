package io.github.nickji2019.kernelsymbolextractor.api;

/** A report whose requested facts have the common candidate view. */
public sealed interface CandidateFactReport extends KernelReport
        permits ProviderExtractionReport, RecognitionReport {
    ExtractionRequestSet request();
    FactLookup<FactValue> fact(String key);
}
