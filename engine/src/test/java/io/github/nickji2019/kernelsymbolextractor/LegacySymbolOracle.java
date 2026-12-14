package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.SymbolSelection;

/** Test-only access to the frozen root-based Symbol implementation for parity checks. */
public final class LegacySymbolOracle {
    private LegacySymbolOracle() {}

    public static KernelEvidenceProvider<SymbolInput> symbols() {
        return KernelExtractors.legacySymbols();
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanLegacySymbols(input, selection, sink);
    }
}
