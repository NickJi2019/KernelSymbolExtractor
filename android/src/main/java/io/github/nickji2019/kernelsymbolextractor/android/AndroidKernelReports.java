package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderExtractionReport;
import io.github.nickji2019.kernelsymbolextractor.api.MergedReport;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.List;

/** Stateless reconciliation of reports selected by the caller. */
public final class AndroidKernelReports {
    private AndroidKernelReports() {}

    public static ExtractionOutcome<MergedReport> merge(ExtractionRequestSet request,
            List<? extends ProviderExtractionReport> reports) {
        return EngineBridge.merge(request, reports);
    }
}
