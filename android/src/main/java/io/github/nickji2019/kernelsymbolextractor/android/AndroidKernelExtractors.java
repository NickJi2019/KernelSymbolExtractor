package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.android.internal.AndroidDecoderFactory;
import io.github.nickji2019.kernelsymbolextractor.api.*;

/** Android artifact entry to the shared blocking analyzer; Code capability joins here in D. */
public final class AndroidKernelExtractors {
    private AndroidKernelExtractors() {}

    public static KernelAnalyzer analyzer() { return KernelExtractors.analyzer(); }

    /** Blocks until the selected prepared FDT, owner borrow, and record sink have terminated. */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(FdtBlob base, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, sink);
    }

    /** Blocks while scanning the prepared base and caller-ordered overlays. */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(FdtBlob base,
            java.util.List<FdtBlob> overlays, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, overlays, sink);
    }

    /** Blocks until the decoder, image lease, and record sink have all terminated. */
    public static ExtractionOutcome<CodeScanSummary> scanCode(CodeInput input,
            CodeRange range, KernelRecordSink sink) {
        return KernelScan.scanCodeInternal(input, range, sink, new AndroidDecoderFactory());
    }

    /** Blocks until the decoder and prepared Image borrow have both terminated. */
    public static ExtractionOutcome<CodeCallArgumentReport> analyzeCodeCallArgument(
            Arm64Image image, CodeCallArgumentQuery query) {
        return KernelScan.analyzeCodeCallArgumentInternal(image, query, new AndroidDecoderFactory());
    }

    /** Blocks until decoder analysis and the prepared Image borrow have both terminated. */
    public static ExtractionOutcome<CodeMemberRelationReport> analyzeCodeMemberRelations(
            Arm64Image image, CodeMemberRelationQuery query) {
        return KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                new AndroidDecoderFactory());
    }
}
