package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore;

/**
 * Package bridge for deterministic direct prepared-scan fault tests.
 */
public final class PreparedBtfScanTestAccess {
    private PreparedBtfScanTestAccess() {
    }

    public static ExtractionOutcome<AnalysisSummary> scanWithLayoutFaults(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults, LayoutTokenStore.Faults validatorFaults) {
        return KernelScan.scanPreparedBtfForTest(request, resource, sink,
                providerFaults, validatorFaults);
    }
}
