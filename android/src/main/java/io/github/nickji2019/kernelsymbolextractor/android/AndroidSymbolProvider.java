package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.SymbolReport;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.LegacyKernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/** Queries one caller-declared symbol source per blocking call. */
public final class AndroidSymbolProvider implements LegacyKernelEvidenceProvider<SymbolInput, SymbolReport> {
    @Override public ExtractionOutcome<SymbolReport> extract(ExtractionRequestSet request, SymbolInput input) {
        return EngineBridge.extractSymbols(request, input);
    }
}
