package io.github.nickji2019.kernelsymbolextractor.api;

/** Common immutable candidate view for one blocking extraction or combination. */
public sealed interface FactReport permits ProviderFactReport, CombinedFactReport {
    AnalysisRequest request();
    ExtractorBuildIdentity producer();
    <T extends FactValue> FactResult<T> result(FactQuery<T> query);
    java.util.List<ProviderAttempt> attempts();
    java.util.List<SourceAttempt> sources();
}
