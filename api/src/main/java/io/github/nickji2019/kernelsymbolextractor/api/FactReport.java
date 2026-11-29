package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Common immutable candidate view for one blocking extraction or combination. */
public sealed interface FactReport extends KernelReport permits ProviderFactReport, CombinedFactReport {
    AnalysisRequest request();
    <T extends FactValue> FactResult<T> result(FactQuery<T> query);
    FactResult<? extends FactValue> fact(String key);
    List<ProviderAttempt> attempts();
    List<SourceAttempt> sources();
}
