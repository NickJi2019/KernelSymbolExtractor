package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelRecognizer;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.util.List;

public final class AndroidConsumerSmoke {
    private AndroidConsumerSmoke() {}

    public static ExtractionOutcome<RecognitionReport> recognizeSymbols(
            ExtractionRequestSet request, SymbolInput first, SymbolInput second) {
        return AndroidKernelRecognizer.recognize(request, List.of(
                RecognitionCall.symbols(first), RecognitionCall.symbols(second)));
    }

    public static FactLookup<FactValue> candidate(CandidateFactReport report, String key) {
        return report.fact(key);
    }
}
