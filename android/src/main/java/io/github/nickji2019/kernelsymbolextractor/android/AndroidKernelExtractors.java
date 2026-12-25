package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.android.internal.AndroidDecoderFactory;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;

/**
 * Android entry points for blocking analysis and synchronous scans.
 * Keep the owner of each prepared resource open until the call returns.
 * The caller remains responsible for closing those owners.
 *
 * <p>Scans deliver provisional records to the sink during the call. Check the
 * terminal outcome before relying on the results. A rejected, failed or cancelled
 * call does not supply a completed report.
 */
public final class AndroidKernelExtractors {
    private AndroidKernelExtractors() {}

    /**
     * Creates an analyzer for the caller's prepared resources.
     *
     * @return a new instance of the shared blocking analyzer
     */
    public static KernelAnalyzer analyzer() { return KernelExtractors.analyzer(); }

    /**
     * Scans a single prepared device tree without applying overlays.
     *
     * @param base prepared flattened device tree selected by the caller
     * @param sink synchronous recipient of the device-tree records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(FdtBlob base, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, sink);
    }

    /**
     * Scans the view produced by applying the overlays to the base in list order.
     * For a base alone, use {@link #scanDeviceTree(FdtBlob, DeviceTreeRecordSink)}.
     *
     * @param base prepared base device tree
     * @param overlays nonempty list of prepared overlays in application order
     * @param sink synchronous recipient of records for the resulting view
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(FdtBlob base,
            java.util.List<FdtBlob> overlays, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, overlays, sink);
    }

    /**
     * Scans the selected range and finishes decoder and lease cleanup before returning.
     *
     * @param input caller-supplied source and mapping
     * @param range half-open range to scan
     * @param sink synchronous recipient of scan records
     * @return the terminal outcome, with coverage counts on completion
     */
    public static ExtractionOutcome<CodeScanSummary> scanCode(CodeInput input,
            CodeRange range, KernelRecordSink sink) {
        return KernelScan.scanCodeInternal(input, range, sink, new AndroidDecoderFactory());
    }

    /**
     * Evaluates one call-argument query and releases the borrowed image before returning.
     *
     * @param image prepared image whose owner remains open during the call
     * @param query caller's query for this image
     * @return the terminal outcome, with the query report on completion
     */
    public static ExtractionOutcome<CodeCallArgumentReport> analyzeCodeCallArgument(
            Arm64Image image, CodeCallArgumentQuery query) {
        return KernelScan.analyzeCodeCallArgumentInternal(image, query, new AndroidDecoderFactory());
    }

    /**
     * Evaluates one relation query and releases the borrowed image before returning.
     *
     * @param image prepared image whose owner remains open during the call
     * @param query caller's query for this image
     * @return the terminal outcome, with the query report on completion
     */
    public static ExtractionOutcome<CodeMemberRelationReport> analyzeCodeMemberRelations(
            Arm64Image image, CodeMemberRelationQuery query) {
        return KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                new AndroidDecoderFactory());
    }
}
