package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.btf.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.internal.input.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;

/** Fault sources stay test-internal; public callers use Path or ByteBuffer directly. */
public final class TestSources {
    private TestSources() {}
    /** Internal reader tests pass an explicit parser kind separately; no public callback is exposed. */
    public static KernelSource borrow(ArtifactSource source) {
        return source == null ? null : KernelSourceAccess.create(SourceKind.ARM64_IMAGE, source, null, null);
    }
    public static ByteBuffer tableBytes(ByteBuffer bytes) { return ModelSupport.copyBytes(bytes, Integer.MAX_VALUE); }
    public static KernelSource androidBoot(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.ANDROID_BOOT, source, null, null); }
    public static KernelSource androidBoot(Path source) { return KernelSource.androidBoot(source); }
    public static KernelSource androidBoot(ByteBuffer source) { return KernelSource.androidBoot(source); }
    public static KernelSource androidBoot(KernelSource source) { return source; }
    public static KernelSource arm64Image(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.ARM64_IMAGE, source, null, null); }
    public static KernelSource arm64Image(Path source) { return KernelSource.arm64Image(source); }
    public static KernelSource arm64Image(ByteBuffer source) { return KernelSource.arm64Image(source); }
    public static KernelSource arm64Image(KernelSource source) { return source; }
    public static KernelSource rawBtf(ArtifactSource source, BtfTarget target) { return KernelSourceAccess.create(SourceKind.RAW_BTF, source, target, null); }
    public static KernelSource rawBtf(Path source, BtfTarget target) { return KernelSource.rawBtf(source, target); }
    public static KernelSource rawBtf(ByteBuffer source, BtfTarget target) { return KernelSource.rawBtf(source, target); }
    public static KernelSource rawBtf(KernelSource source, BtfTarget target) { return source; }
    public static KernelSource sysfsBtf(ArtifactSource source, BtfTarget target) { return KernelSourceAccess.create(SourceKind.SYSFS_BTF_VMLINUX, source, target, null); }
    public static KernelSource sysfsBtf(Path source, BtfTarget target) { return KernelSource.sysfsBtf(source, target); }
    public static KernelSource sysfsBtf(ByteBuffer source, BtfTarget target) { return KernelSource.sysfsBtf(source, target); }
    public static KernelSource sysfsBtf(KernelSource source, BtfTarget target) { return source; }
    public static KernelSource systemMap(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL); }
    public static KernelSource systemMap(Path source) { return KernelSource.systemMap(source); }
    public static KernelSource systemMap(ByteBuffer source) { return KernelSource.systemMap(source); }
    public static KernelSource systemMap(KernelSource source) { return source; }
    public static KernelSource kallsymsText(ArtifactSource source, AddressSpace space) { return KernelSourceAccess.create(SourceKind.KALLSYMS_TEXT, source, null, space); }
    public static KernelSource kallsymsText(Path source, AddressSpace space) { return KernelSource.kallsymsText(source, space); }
    public static KernelSource kallsymsText(ByteBuffer source, AddressSpace space) { return KernelSource.kallsymsText(source, space); }
    public static KernelSource kallsymsText(KernelSource source, AddressSpace space) { return source; }
    public static KernelSource procKallsyms(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.PROC_KALLSYMS, source, null, AddressSpace.RUNTIME_VIRTUAL); }
    public static KernelSource procKallsyms(Path source) { return KernelSource.procKallsyms(source); }
    public static KernelSource procKallsyms(ByteBuffer source) { return KernelSource.procKallsyms(source); }
    public static KernelSource procKallsyms(KernelSource source) { return source; }
    public static KernelSource elfVmlinux(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.ELF_VMLINUX, source, null, null); }
    public static KernelSource elfVmlinux(Path source) { return KernelSource.elfVmlinux(source); }
    public static KernelSource elfVmlinux(ByteBuffer source) { return KernelSource.elfVmlinux(source); }
    public static KernelSource elfVmlinux(KernelSource source) { return source; }
    public static KernelSource rawFdt(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.RAW_FDT, source, null, null); }
    public static KernelSource rawFdt(Path source) { return KernelSource.rawFdt(source); }
    public static KernelSource rawFdt(ByteBuffer source) { return KernelSource.rawFdt(source); }
    public static KernelSource rawFdt(KernelSource source) { return source; }
    public static KernelSource vendorBoot(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.VENDOR_BOOT, source, null, null); }
    public static KernelSource vendorBoot(Path source) { return KernelSource.vendorBoot(source); }
    public static KernelSource vendorBoot(ByteBuffer source) { return KernelSource.vendorBoot(source); }
    public static KernelSource vendorBoot(KernelSource source) { return source; }
    public static KernelSource dtbo(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.DTBO, source, null, null); }
    public static KernelSource dtbo(Path source) { return KernelSource.dtbo(source); }
    public static KernelSource dtbo(ByteBuffer source) { return KernelSource.dtbo(source); }
    public static KernelSource dtbo(KernelSource source) { return source; }
    public static KernelSource elfWithDeviceTrees(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.ELF_DEVICE_TREES, source, null, null); }
    public static KernelSource elfWithDeviceTrees(Path source) { return KernelSource.elfWithDeviceTrees(source); }
    public static KernelSource elfWithDeviceTrees(ByteBuffer source) { return KernelSource.elfWithDeviceTrees(source); }
    public static KernelSource elfWithDeviceTrees(KernelSource source) { return source; }
    public static KernelSource iomem(ArtifactSource source) { return KernelSourceAccess.create(SourceKind.IOMEM, source, null, null); }
    public static KernelSource iomem(Path source) { return KernelSource.iomem(source); }
    public static KernelSource iomem(ByteBuffer source) { return KernelSource.iomem(source); }
    public static KernelSource iomem(KernelSource source) { return source; }
    public static BtfInput.Raw rawInput(ArtifactSource source, BtfTarget target) { return new BtfInput.Raw(rawBtf(source, target), target); }
    public static SymbolInput.SystemMap symbolSystemMap(ArtifactSource source) { return new SymbolInput.SystemMap(systemMap(source)); }
    public static SymbolInput.KallsymsText symbolKallsymsText(ArtifactSource source, AddressSpace space) { return new SymbolInput.KallsymsText(kallsymsText(source, space), space); }
    public static SymbolInput.ProcKallsyms symbolProcKallsyms(ArtifactSource source) { return new SymbolInput.ProcKallsyms(procKallsyms(source)); }
    public static SymbolInput.AndroidBoot symbolAndroidBoot(ArtifactSource source) { return new SymbolInput.AndroidBoot(androidBoot(source)); }
    public static SymbolInput.Arm64Image symbolArm64Image(ArtifactSource source) { return new SymbolInput.Arm64Image(arm64Image(source)); }
    public static SymbolInput.Vmlinux symbolVmlinux(ArtifactSource source) { return new SymbolInput.Vmlinux(elfVmlinux(source)); }
    public static KernelInput inputAndroidBoot(ArtifactSource source, BtfTarget target, UInt64 offset) { return KernelInput.androidBoot(androidBoot(source), target, offset); }
    public static KernelInput inputArm64Image(ArtifactSource source, BtfTarget target) { return KernelInput.arm64Image(arm64Image(source), target); }
    public static KernelInput inputVmlinux(ArtifactSource source, BtfTarget target) { return KernelInput.vmlinux(elfVmlinux(source), target); }
    public static KernelInput inputRawBtf(ArtifactSource source, BtfTarget target) { return KernelInput.rawBtf(rawBtf(source, target), target); }
    public static KernelInput inputSysfsBtf(ArtifactSource source, BtfTarget target) { return KernelInput.sysfsBtf(sysfsBtf(source, target), target); }
    public static KernelInput inputSystemMap(ArtifactSource source) { return KernelInput.systemMap(systemMap(source)); }
    public static KernelInput inputKallsymsText(ArtifactSource source, AddressSpace space) { return KernelInput.kallsymsText(kallsymsText(source, space), space); }
    public static KernelInput inputProcKallsyms(ArtifactSource source) { return KernelInput.procKallsyms(procKallsyms(source)); }
    public static KernelInput inputRawFdt(ArtifactSource source) { return KernelInput.rawFdt(rawFdt(source)); }
    public static KernelInput inputVendorBoot(ArtifactSource source) { return KernelInput.vendorBoot(vendorBoot(source)); }
    public static KernelInput inputDtbo(ArtifactSource source) { return KernelInput.dtbo(dtbo(source)); }
    public static KernelInput inputElfWithDeviceTrees(ArtifactSource source) { return KernelInput.elfWithDeviceTrees(elfWithDeviceTrees(source)); }
    public static StaticDataInput.AndroidBootWithFacts staticBoot(ArtifactSource source, UInt64 offset, FactReport facts) { return new StaticDataInput.AndroidBootWithFacts(androidBoot(source), offset, facts); }
    public static BtfConversionOutcome convertRaw(ArtifactSource source, BtfTarget target) { return KernelBtfConversions.convert(rawBtf(source, target), target); }
    public static ExtractionOutcome<AnalysisSummary> scanRaw(AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, rawBtf(source, target), target, sink); }
    public static BtfConversionOutcome convertSysfs(ArtifactSource source, BtfTarget target) { return KernelBtfConversions.convert(sysfsBtf(source, target), target); }
    public static ExtractionOutcome<AnalysisSummary> scanSysfs(AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, sysfsBtf(source, target), target, sink); }
    public static BtfConversionOutcome convertBoot(ArtifactSource source, BtfTarget target) { return KernelBtfConversions.convert(androidBoot(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanBoot(AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, androidBoot(source), target, sink); }
    public static BtfConversionOutcome convertImage(ArtifactSource source, BtfTarget target) { return KernelBtfConversions.convert(arm64Image(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanImage(AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, arm64Image(source), target, sink); }
    public static BtfConversionOutcome convertElf(ArtifactSource source, BtfTarget target) { return KernelBtfConversions.convert(elfVmlinux(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanElf(AnalysisRequest request, ArtifactSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, elfVmlinux(source), target, sink); }
    public static BtfInput.Raw rawInput(KernelSource source, BtfTarget target) { return new BtfInput.Raw(rawBtf(source, target), target); }
    public static SymbolInput.SystemMap symbolSystemMap(KernelSource source) { return new SymbolInput.SystemMap(systemMap(source)); }
    public static SymbolInput.KallsymsText symbolKallsymsText(KernelSource source, AddressSpace space) { return new SymbolInput.KallsymsText(kallsymsText(source, space), space); }
    public static SymbolInput.ProcKallsyms symbolProcKallsyms(KernelSource source) { return new SymbolInput.ProcKallsyms(procKallsyms(source)); }
    public static SymbolInput.AndroidBoot symbolAndroidBoot(KernelSource source) { return new SymbolInput.AndroidBoot(androidBoot(source)); }
    public static SymbolInput.Arm64Image symbolArm64Image(KernelSource source) { return new SymbolInput.Arm64Image(arm64Image(source)); }
    public static SymbolInput.Vmlinux symbolVmlinux(KernelSource source) { return new SymbolInput.Vmlinux(elfVmlinux(source)); }
    public static KernelInput inputAndroidBoot(KernelSource source, BtfTarget target, UInt64 offset) { return KernelInput.androidBoot(androidBoot(source), target, offset); }
    public static KernelInput inputArm64Image(KernelSource source, BtfTarget target) { return KernelInput.arm64Image(arm64Image(source), target); }
    public static KernelInput inputVmlinux(KernelSource source, BtfTarget target) { return KernelInput.vmlinux(elfVmlinux(source), target); }
    public static KernelInput inputRawBtf(KernelSource source, BtfTarget target) { return KernelInput.rawBtf(rawBtf(source, target), target); }
    public static KernelInput inputSysfsBtf(KernelSource source, BtfTarget target) { return KernelInput.sysfsBtf(sysfsBtf(source, target), target); }
    public static KernelInput inputSystemMap(KernelSource source) { return KernelInput.systemMap(systemMap(source)); }
    public static KernelInput inputKallsymsText(KernelSource source, AddressSpace space) { return KernelInput.kallsymsText(kallsymsText(source, space), space); }
    public static KernelInput inputProcKallsyms(KernelSource source) { return KernelInput.procKallsyms(procKallsyms(source)); }
    public static KernelInput inputRawFdt(KernelSource source) { return KernelInput.rawFdt(rawFdt(source)); }
    public static KernelInput inputVendorBoot(KernelSource source) { return KernelInput.vendorBoot(vendorBoot(source)); }
    public static KernelInput inputDtbo(KernelSource source) { return KernelInput.dtbo(dtbo(source)); }
    public static KernelInput inputElfWithDeviceTrees(KernelSource source) { return KernelInput.elfWithDeviceTrees(elfWithDeviceTrees(source)); }
    public static StaticDataInput.AndroidBootWithFacts staticBoot(KernelSource source, UInt64 offset, FactReport facts) { return new StaticDataInput.AndroidBootWithFacts(androidBoot(source), offset, facts); }
    public static BtfConversionOutcome convertRaw(KernelSource source, BtfTarget target) { return KernelBtfConversions.convert(rawBtf(source, target), target); }
    public static ExtractionOutcome<AnalysisSummary> scanRaw(AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, rawBtf(source, target), target, sink); }
    public static BtfConversionOutcome convertSysfs(KernelSource source, BtfTarget target) { return KernelBtfConversions.convert(sysfsBtf(source, target), target); }
    public static ExtractionOutcome<AnalysisSummary> scanSysfs(AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, sysfsBtf(source, target), target, sink); }
    public static BtfConversionOutcome convertBoot(KernelSource source, BtfTarget target) { return KernelBtfConversions.convert(androidBoot(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanBoot(AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, androidBoot(source), target, sink); }
    public static BtfConversionOutcome convertImage(KernelSource source, BtfTarget target) { return KernelBtfConversions.convert(arm64Image(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanImage(AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, arm64Image(source), target, sink); }
    public static BtfConversionOutcome convertElf(KernelSource source, BtfTarget target) { return KernelBtfConversions.convert(elfVmlinux(source), target); }
    public static ExtractionOutcome<AnalysisSummary> scanElf(AnalysisRequest request, KernelSource source, BtfTarget target, KernelRecordSink sink) { return KernelBtfConversions.scan(request, elfVmlinux(source), target, sink); }
}
