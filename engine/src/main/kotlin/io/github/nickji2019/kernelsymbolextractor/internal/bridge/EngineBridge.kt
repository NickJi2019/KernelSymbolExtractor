package io.github.nickji2019.kernelsymbolextractor.internal.bridge

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.code.CodeScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.staticdata.StaticDataExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.CandidateReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestValidator
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode

@InternalEngineApi
object EngineBridge {
    @JvmStatic
    fun validateRecognitionRequest(request: ExtractionRequestSet?): StableCode? {
        if (request == null) return StableCode("request.invalid")
        if (request.facts().any { fact -> fact.probes().any {
            !ProviderProbeCatalog.recognizerSupports(it)
        } }) return StableCode("request.unsupported_probe_in_recognizer")
        return RequestValidator.validate(request, StandardLimits.btf)
    }

    @JvmStatic
    fun reconcileCandidates(request: ExtractionRequestSet,
        runs: List<ProviderAttempt>): ExtractionOutcome<RecognitionReport> = try {
        ExtractionOutcome.Completed(CandidateReconciler.reconcile(
            request, BuildIdentityProvider.current(), runs))
    } catch (_: Exception) {
        ExtractionOutcome.Failed(FailureStage.RECONCILIATION,
            ExtractionFailure(StableCode("recognition.failed"), StableCode("recognition.reconciliation")))
    }

    @JvmStatic
    fun convertBtf(source: ArtifactSource?, kind: SourceKind, target: BtfTarget?): BtfConversionOutcome =
        ExtractionCoordinator.convert(source, kind, target, StandardLimits.btf)

    @JvmStatic
    fun extractBtf(request: ExtractionRequestSet?, materials: List<BtfMaterial>?): ExtractionOutcome<BtfReport> =
        ExtractionCoordinator.extractBtf(request, materials, StandardLimits.btf)

    @JvmStatic
    fun extractRawBtf(request: ExtractionRequestSet?, raw: BtfInput.Raw): ExtractionOutcome<BtfReport> =
        when (val converted = ExtractionCoordinator.convert(raw.source(), SourceKind.RAW_BTF,
            raw.target(), StandardLimits.btf)) {
            is BtfConversionOutcome.Completed ->
                ExtractionCoordinator.extractBtf(request, listOf(converted.material()), StandardLimits.btf)
            is BtfConversionOutcome.Rejected -> ExtractionOutcome.Rejected(converted.stage(), converted.failure())
            is BtfConversionOutcome.Failed -> ExtractionOutcome.Failed(converted.stage(), converted.failure())
            is BtfConversionOutcome.Cancelled -> ExtractionOutcome.Cancelled(converted.reason())
        }

    @JvmStatic
    fun scanRawBtf(request: AnalysisRequest?, raw: BtfInput.Raw,
        sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scan(request, raw, sink)

    @JvmStatic
    fun scanBtfSource(request: AnalysisRequest, source: ArtifactSource, kind: SourceKind,
        target: BtfTarget, sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink)

    @JvmStatic
    fun scanBtfSourceWithLayoutFaults(request: AnalysisRequest, source: ArtifactSource,
        kind: SourceKind, target: BtfTarget, sink: KernelRecordSink,
        faults: io.github.nickji2019.kernelsymbolextractor.internal.btf.LayoutTokenStore.Faults):
        ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink,
            layoutFaults = faults)

    @JvmStatic
    fun extractSymbols(request: ExtractionRequestSet?, input: SymbolInput?): ExtractionOutcome<SymbolReport> =
        SymbolExtractionCoordinator.extract(request, input, StandardLimits.btf)

    @JvmStatic
    fun scanSymbols(input: SymbolInput, selection: SymbolSelection,
        sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        SymbolScanCoordinator.scan(input, selection, sink)

    @JvmStatic
    fun extractStaticData(request: ExtractionRequestSet?, input: StaticDataInput?): ExtractionOutcome<StaticDataReport> =
        StaticDataExtractionCoordinator.extract(request, input, StandardLimits.btf)

    @JvmStatic
    fun scanCode(input: CodeInput, range: CodeRange, factory: Aarch64Decoder.Factory,
        sink: KernelRecordSink): ExtractionOutcome<CodeScanSummary> =
        CodeScanCoordinator.scan(input, range, factory, sink)

    @JvmStatic
    fun merge(request: ExtractionRequestSet?, reports: List<ProviderExtractionReport>?): ExtractionOutcome<MergedReport> =
        ReportMerger.merge(request, reports, StandardLimits.btf)
}
