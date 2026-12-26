/*
 * Collects the Android-facing kernel extractor entry points.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;

/**
 * Android entry points for blocking analysis and synchronous scans. Keep the owner of each prepared
 * resource open until the call returns. The caller remains responsible for closing those owners.
 *
 * <p>Scans deliver provisional records to the sink during the call. Check the terminal outcome
 * before relying on the results. A rejected, failed or cancelled call does not supply a completed
 * report.
 */
public final class AndroidKernelExtractors {
    /** Prevents instantiation of this Android extractor utility class. */
    private AndroidKernelExtractors() {}

    /**
     * Creates an analyzer for the caller's prepared resources.
     *
     * @return a new instance of the shared blocking analyzer
     */
    public static KernelAnalyzer analyzer() {
        return KernelExtractors.analyzer();
    }

    /**
     * Scans a single prepared device tree without applying overlays.
     *
     * @param base prepared flattened device tree selected by the caller
     * @param sink synchronous recipient of the device-tree records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(
            FdtBlob base, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, sink);
    }

    /**
     * Scans the view produced by applying the overlays to the base in list order. For a base alone,
     * use {@link #scanDeviceTree(FdtBlob, DeviceTreeRecordSink)}.
     *
     * @param base prepared base device tree
     * @param overlays nonempty list of prepared overlays in application order
     * @param sink synchronous recipient of records for the resulting view
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(
            FdtBlob base, java.util.List<FdtBlob> overlays, DeviceTreeRecordSink sink) {
        return KernelExtractors.scanDeviceTree(base, overlays, sink);
    }
}
