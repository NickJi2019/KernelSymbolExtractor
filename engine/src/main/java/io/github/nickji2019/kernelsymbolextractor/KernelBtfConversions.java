package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.Set;

/** Blocking conversion and streaming for BTF-bearing source formats. */
public final class KernelBtfConversions {
    private KernelBtfConversions() {}
    private static final Set<SourceKind> KINDS = Set.of(SourceKind.RAW_BTF,
            SourceKind.SYSFS_BTF_VMLINUX, SourceKind.ANDROID_BOOT,
            SourceKind.ARM64_IMAGE, SourceKind.ELF_VMLINUX);

    private static String invalid(KernelSource source, BtfTarget target) {
        if (source == null || target == null) return "object.null";
        if (!KINDS.contains(source.kind())) return "btf.input_invalid";
        if (source.btfTarget().isPresent() && source.btfTarget().get() != target) return "btf.target_mismatch";
        return null;
    }

    /**
     * Converts the selected source; returned bytes are independent of its input lifetime.
     * @param source input kept stable until this call returns
     * @param target kernel target for interpreting the BTF table
     * @return conversion outcome, including rejection or failure details
     */
    public static BtfConversionOutcome convert(KernelSource source, BtfTarget target) {
        String reason = invalid(source, target);
        if (reason != null) return new BtfConversionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(reason)));
        return EngineBridge.convertBtf(source, source.kind(), target);
    }

    /**
     * Streams BTF records from the selected source under the existing record protocol.
     * @param request requested facts and output selection
     * @param source input kept stable until this call returns
     * @param target kernel target for interpreting the BTF table
     * @param sink synchronous recipient of the selected records
     * @return terminal scan summary or rejection details
     */
    public static ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) {
        String reason = invalid(source, target);
        if (reason != null) return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(reason)));
        return KernelScan.scanBtfSourceInternal(request, source, source.kind(), target, sink);
    }
}
