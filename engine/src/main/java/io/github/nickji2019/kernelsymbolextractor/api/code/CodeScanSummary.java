package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

/** Terminal source metadata and coverage counts for one code range. */
public record CodeScanSummary(AnalysisSummary analysis, CodeRange range,
        long emittedWords, long recognizedWords, long otherWords, long undecodedWords,
        boolean rawCoverageComplete) {
    public CodeScanSummary {
        ModelSupport.require(analysis, "analysis");
        ModelSupport.require(range, "range");
        long total;
        try { total = Math.addExact(Math.addExact(recognizedWords, otherWords), undecodedWords); }
        catch (ArithmeticException overflow) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "codeScanSummary");
        }
        if (emittedWords < 0 || recognizedWords < 0 || otherWords < 0 || undecodedWords < 0
                || recognizedWords > emittedWords || otherWords > emittedWords
                || undecodedWords > emittedWords
                || total != emittedWords
                || (rawCoverageComplete && (emittedWords != range.wordCount()
                || analysis.sourceCounts().size() != 1
                || !Long.valueOf(1).equals(analysis.sourceCounts().get(SourceState.READY)))))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "codeScanSummary");
    }
}
