package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;

/**
 * Test-only access to the frozen root-based Symbol implementation for parity checks.
 */
public final class LegacySymbolOracle {
    private LegacySymbolOracle() {
    }

    public static KernelEvidenceProvider<SymbolInput> symbols() {
        return KernelExtractors.legacySymbols();
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanLegacySymbols(input, selection, sink);
    }
}
