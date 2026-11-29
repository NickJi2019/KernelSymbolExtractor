package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import java.nio.ByteBuffer;
import java.util.List;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** Compiled only against staged public Maven artifacts. */
public final class JavaConsumerSmoke {
    private JavaConsumerSmoke() {}

    public static ExtractionOutcome<BtfReport> extractBtf(
            LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport> provider,
            ExtractionRequestSet request, BtfMaterial material) {
        return provider.extract(request, List.of(material));
    }

    public static ExtractionOutcome<SymbolReport> extractSymbols(
            LegacyKernelEvidenceProvider<SymbolInput, SymbolReport> provider,
            ExtractionRequestSet request, ArtifactSource snapshot) {
        return provider.extract(request, new SymbolInput.ProcKallsyms(snapshot));
    }

    public static BtfMaterial constructMaterial() {
        return new BtfMaterial(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE, SourceState.READY, new StableCode("btf.ready"),
                UInt64.fromBits(1), List.of(), BtfData.copyOf(ByteBuffer.wrap(new byte[] {1})));
    }

    public static BtfReport constructReport() {
        FactRequirement fact = new FactRequirement("task_struct.cred",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(new ProbeSpec.BtfMemberOffset("task_struct", List.of("cred"))),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(fact));
        ExtractorBuildIdentity producer = new ExtractorBuildIdentity(
                DistributionKind.LOCAL, "io.github.nickji2019:kernel-symbol-extractor",
                "0.1.0-SNAPSHOT", null, SourceTreeState.DIRTY);
        ProviderReport run = new ProviderReport(ProviderKind.BTF,
                ProviderTerminalState.NOT_APPLICABLE, new StableCode("btf.absent"),
                producer, List.of(), List.of(new SourceReport(SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF, SourceState.BTF_ABSENT, UInt64.fromBits(1),
                        new StableCode("btf.absent"), List.of(), List.of(
                                new ProviderObservation.Unavailable(fact.key(), fact.probes().get(0),
                                        new StableCode("btf.absent"))))));
        BtfReport report = new BtfReport(request, producer, run);
        return report;
    }

    public static ProbeLookup<FactValue.OffsetValue> memberOffset(MemberOffsetResults report,
            String type, List<String> memberPath) {
        return report.memberOffset(type, memberPath);
    }

    public static FactLookup<FactValue> candidate(CandidateFactReport report, String key) {
        return report.fact(key);
    }

    public static KernelEvidenceProvider<SymbolInput> symbolsFromJvm() {
        return KernelExtractors.symbols();
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbolRecords(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelExtractors.scanSymbols(input, selection, sink);
    }

    public static FactResult<FactValue.OffsetValue> typedFact(ProviderFactReport report) {
        FactQuery.MemberOffset query = new FactQuery.MemberOffset("cred.usage", "cred",
                List.of("usage"), new VerificationPolicy.RequireIndependentFamilies(1));
        return report.result(query);
    }

    public static CombinedFactReport directInitializedObject(ArtifactSource boot,
            BtfMaterial material, UInt64 textImageOffset) {
        var object = new FactQuery.InitializedObject("cred.initialized", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        var btf = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.btf()
                .extract(request, new BtfInput.Materials(List.of(material)))).report();
        var symbol = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.symbols()
                .extract(request, new SymbolInput.AndroidBoot(boot))).report();
        var dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol))).report();
        var data = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.staticData()
                .extract(request, new StaticDataInput.AndroidBootWithFacts(
                        boot, textImageOffset, dependencies))).report();
        return ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol, data))).report();
    }
}
