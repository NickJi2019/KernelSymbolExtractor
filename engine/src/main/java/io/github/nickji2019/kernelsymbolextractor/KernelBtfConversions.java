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

/**
 * Explicit, blocking BTF material preparation for pure JVM callers.
 */
public final class KernelBtfConversions {
    private KernelBtfConversions() {
    }

    public static BtfConversionOutcome fromRaw(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.RAW_BTF, target);
    }

    public static BtfConversionOutcome fromSysfsVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.SYSFS_BTF_VMLINUX, target);
    }

    public static BtfConversionOutcome fromAndroidBoot(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ANDROID_BOOT, target);
    }

    public static BtfConversionOutcome fromArm64Image(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ARM64_IMAGE, target);
    }

    public static BtfConversionOutcome fromVmlinux(ArtifactSource source, BtfTarget target) {
        return EngineBridge.convertBtf(source, SourceKind.ELF_VMLINUX, target);
    }

    public static ExtractionOutcome<AnalysisSummary> scanFromSysfsVmlinux(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(request, source, SourceKind.SYSFS_BTF_VMLINUX,
                target, sink);
    }

    public static ExtractionOutcome<AnalysisSummary> scanFromAndroidBoot(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(request, source, SourceKind.ANDROID_BOOT,
                target, sink);
    }

    public static ExtractionOutcome<AnalysisSummary> scanFromArm64Image(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(request, source, SourceKind.ARM64_IMAGE,
                target, sink);
    }

    public static ExtractionOutcome<AnalysisSummary> scanFromVmlinux(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelScan.scanBtfSourceInternal(request, source, SourceKind.ELF_VMLINUX,
                target, sink);
    }
}
