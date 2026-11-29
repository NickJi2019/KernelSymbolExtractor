package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.BtfReport;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.LegacyKernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.List;

/** Queries only caller supplied BTF tables. */
public final class AndroidBtfProvider implements LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport> {
    @Override public ExtractionOutcome<BtfReport> extract(ExtractionRequestSet request, List<BtfMaterial> input) {
        return EngineBridge.extractBtf(request, input);
    }
}
