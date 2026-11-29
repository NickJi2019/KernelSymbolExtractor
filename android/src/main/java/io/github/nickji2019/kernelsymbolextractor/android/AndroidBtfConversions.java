package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/** Explicit source conversion before a BTF provider call. */
public final class AndroidBtfConversions {
    private AndroidBtfConversions() {}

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
        return KernelBtfConversions.scanFromSysfsVmlinux(request, source, target, sink);
    }
    public static ExtractionOutcome<AnalysisSummary> scanFromAndroidBoot(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelBtfConversions.scanFromAndroidBoot(request, source, target, sink);
    }
    public static ExtractionOutcome<AnalysisSummary> scanFromArm64Image(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelBtfConversions.scanFromArm64Image(request, source, target, sink);
    }
    public static ExtractionOutcome<AnalysisSummary> scanFromVmlinux(
            AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) {
        return KernelBtfConversions.scanFromVmlinux(request, source, target, sink);
    }
}
