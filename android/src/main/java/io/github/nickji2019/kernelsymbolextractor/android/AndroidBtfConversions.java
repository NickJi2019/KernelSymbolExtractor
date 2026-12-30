package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;

/** Android facade for the shared blocking BTF conversion contract. */
public final class AndroidBtfConversions {
    private AndroidBtfConversions() {}

    /** Converts selected bytes into independent BTF material. */
    public static BtfConversionOutcome convert(KernelSource source, BtfTarget target) {
        return KernelBtfConversions.convert(source, target);
    }

    /** Streams BTF records on the calling thread. */
    public static ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelBtfConversions.scan(request, source, target, sink);
    }
}
