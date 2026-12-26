/*
 * Provides conversion and scan entry points for BTF found in common kernel artifact formats.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/** Explicit, blocking BTF material preparation for pure JVM callers. */
public final class KernelBtfConversions {
    /** Prevents instantiation of the BTF conversion utility class. */
    private KernelBtfConversions() {}

    /**
     * Converts an artifact containing raw BTF using the specified target metadata.
     *
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @return BTF conversion outcome for the raw artifact source
     */
    public static BtfConversionOutcome fromRaw(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.RAW_BTF, target);
    }

    /**
     * Converts BTF extracted from a sysfs vmlinux artifact.
     *
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @return BTF conversion outcome for a sysfs vmlinux source
     */
    public static BtfConversionOutcome fromSysfsVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.SYSFS_BTF_VMLINUX, target);
    }

    /**
     * Converts BTF extracted from an Android boot artifact.
     *
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @return BTF conversion outcome for an Android boot image source
     */
    public static BtfConversionOutcome fromAndroidBoot(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ANDROID_BOOT, target);
    }

    /**
     * Converts BTF extracted from an arm64 Image artifact.
     *
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @return BTF conversion outcome for an arm64 image source
     */
    public static BtfConversionOutcome fromArm64Image(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ARM64_IMAGE, target);
    }

    /**
     * Converts BTF from a vmlinux artifact.
     *
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @return BTF conversion outcome for a vmlinux source
     */
    public static BtfConversionOutcome fromVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ELF_VMLINUX, target);
    }

    /**
     * Scans BTF from a sysfs vmlinux source and streams matching records to the sink.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @param sink destination for streamed analysis records
     * @return analysis outcome and summary for the scanned source
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromSysfsVmlinux(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(
                request, source, SourceKind.SYSFS_BTF_VMLINUX, target, sink);
    }

    /**
     * Scans BTF from an Android boot source and streams matching records to the sink.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @param sink destination for streamed analysis records
     * @return analysis outcome and summary for the scanned source
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromAndroidBoot(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(
                request, source, SourceKind.ANDROID_BOOT, target, sink);
    }

    /**
     * Scans BTF from an arm64 Image source and streams matching records to the sink.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @param sink destination for streamed analysis records
     * @return analysis outcome and summary for the scanned source
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromArm64Image(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(
                request, source, SourceKind.ARM64_IMAGE, target, sink);
    }

    /**
     * Scans BTF from a vmlinux source and streams matching records to the sink.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param source artifact source containing the BTF input
     * @param target BTF target architecture and format requirements
     * @param sink destination for streamed analysis records
     * @return analysis outcome and summary for the scanned source
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromVmlinux(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(
                request, source, SourceKind.ELF_VMLINUX, target, sink);
    }
}
