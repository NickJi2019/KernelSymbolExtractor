package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.util.List;

public final class AndroidConsumerSmoke {
    private AndroidConsumerSmoke() {}

    public static ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request, List<KernelInput> inputs, List<ProviderCall<?>> calls) {
        return AndroidKernelExtractors.analyzer().analyze(request, inputs, calls);
    }

    public static ExtractionOutcome<CombinedFactReport> merge(
            AnalysisRequest request, List<ProviderFactReport> reports) {
        return KernelExtractors.merge(request, reports);
    }

    public static <T extends FactValue> FactResult<T> result(FactReport report, FactQuery<T> query) {
        return report.result(query);
    }
}
