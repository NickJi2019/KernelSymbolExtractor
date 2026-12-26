/*
 * Adapts engine BTF conversions and providers to Android resource and runtime entry points.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/**
 * Converts caller-supplied bytes to BTF material or scans them in a blocking call. The caller owns
 * the source. Each call closes any read lease it opens before returning.
 *
 * <p>For a conversion, check the outcome first. A {@code BtfConversionOutcome.Completed} carries a
 * material even for an empty source or a read failure. Check the material's {@code state()} before
 * using {@code data()}. Only {@code READY} supplies data, which remains readable after the lease
 * closes. For other states, inspect {@code reasonCode()}.
 *
 * <p>Scans deliver records synchronously on the calling thread. Candidates remain provisional until
 * their terminal records arrive. Check the returned outcome for rejection, failure or cancellation
 * before using a completed scan's summary.
 */
public final class AndroidBtfConversions {
    /** Prevents instantiation of this Android conversion utility class. */
    private AndroidBtfConversions() {}

    /**
     * Converts a standalone BTF table.
     *
     * @param source raw table bytes supplied by the caller
     * @param target caller declaration of the table's target architecture and byte order
     * @return the terminal conversion outcome, with a material on completion
     */
    public static BtfConversionOutcome fromRaw(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.RAW_BTF, target);
    }

    /**
     * Converts a snapshot of the kernel's sysfs BTF export.
     *
     * @param source stable view of the exported bytes
     * @param target target platform declared by the caller
     * @return the terminal conversion outcome, with a material on completion
     */
    public static BtfConversionOutcome fromSysfsVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.SYSFS_BTF_VMLINUX, target);
    }

    /**
     * Converts the BTF material in an Android boot image.
     *
     * @param source complete boot image supplied by the caller
     * @param target target platform declared by the caller
     * @return the terminal conversion outcome, including the source state on completion
     */
    public static BtfConversionOutcome fromAndroidBoot(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ANDROID_BOOT, target);
    }

    /**
     * Converts BTF material from an ARM64 kernel image.
     *
     * @param source kernel image bytes, which may be gzip-compressed
     * @param target target platform declared by the caller
     * @return the terminal conversion outcome, including the conversion steps on completion
     */
    public static BtfConversionOutcome fromArm64Image(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ARM64_IMAGE, target);
    }

    /**
     * Converts BTF material from an ELF vmlinux file.
     *
     * @param source bytes of the ELF file
     * @param target target platform declared by the caller
     * @return the terminal conversion outcome, including the source state on completion
     */
    public static BtfConversionOutcome fromVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ELF_VMLINUX, target);
    }

    /**
     * Scans a snapshot of the kernel's sysfs BTF export.
     *
     * @param request BTF queries to evaluate against the snapshot
     * @param source stable view of the exported bytes
     * @param target target platform declared by the caller
     * @param sink synchronous recipient of the scan records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromSysfsVmlinux(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelBtfConversions.scanFromSysfsVmlinux(request, source, target, sink);
    }

    /**
     * Scans BTF material in an Android boot image.
     *
     * @param request BTF queries to evaluate
     * @param source complete boot image supplied by the caller
     * @param target target platform declared by the caller
     * @param sink synchronous recipient of the scan records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromAndroidBoot(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelBtfConversions.scanFromAndroidBoot(request, source, target, sink);
    }

    /**
     * Scans BTF material in an ARM64 kernel image.
     *
     * @param request BTF queries to evaluate
     * @param source kernel image bytes, which may be gzip-compressed
     * @param target target platform declared by the caller
     * @param sink synchronous recipient of the scan records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromArm64Image(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelBtfConversions.scanFromArm64Image(request, source, target, sink);
    }

    /**
     * Scans BTF material in an ELF vmlinux file.
     *
     * @param request BTF queries to evaluate
     * @param source bytes of the ELF file
     * @param target target platform declared by the caller
     * @param sink synchronous recipient of the scan records
     * @return the terminal outcome, with a summary on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanFromVmlinux(
            AnalysisRequest request,
            ArtifactSource source,
            BtfTarget target,
            KernelRecordSink sink) {
        return KernelBtfConversions.scanFromVmlinux(request, source, target, sink);
    }
}
