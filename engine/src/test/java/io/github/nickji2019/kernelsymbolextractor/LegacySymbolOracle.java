/*
 * Provides test access to the legacy symbol provider and scan oracle.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;

/** Test-only access to the frozen root-based Symbol implementation for parity checks. */
public final class LegacySymbolOracle {
    /** Prevents construction of this test access utility. */
    private LegacySymbolOracle() {}

    /** Returns the legacy symbol evidence provider used by tests. */
    public static KernelEvidenceProvider<SymbolInput> symbols() {
        return KernelExtractors.legacySymbols();
    }

    /** Scans selected symbols and writes their records to the supplied sink. */
    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanLegacySymbols(input, selection, sink);
    }
}
