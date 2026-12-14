package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.internal.btf.LayoutTokenStore;

/** Package bridge for deterministic direct prepared-scan fault tests. */
public final class PreparedBtfScanTestAccess {
    private PreparedBtfScanTestAccess() {}

    public static ExtractionOutcome<AnalysisSummary> scanWithLayoutFaults(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults, LayoutTokenStore.Faults validatorFaults) {
        return KernelScan.scanPreparedBtfForTest(request, resource, sink,
                providerFaults, validatorFaults);
    }
}
