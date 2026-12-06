package io.github.nickji2019.kernelsymbolextractor.internal.bridge

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.code.CodeScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.staticdata.StaticDataExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestValidator
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialView
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputCleanupFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.AnalysisScope
import io.github.nickji2019.kernelsymbolextractor.internal.input.OwnedPreparedSymbolAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import java.util.function.BiFunction
import java.util.function.Function
import io.github.nickji2019.kernelsymbolextractor.internal.session.RootMaterial
import io.github.nickji2019.kernelsymbolextractor.internal.session.ImagePreparer
import io.github.nickji2019.kernelsymbolextractor.internal.session.PreparedMaterial

@InternalEngineApi
object EngineBridge {
    @JvmStatic
    fun isCleanupFailure(failure: Throwable): Boolean = failure is InputCleanupFailed

    @JvmStatic
    fun isSourceContractFailure(failure: Throwable): Boolean =
        failure is InputFailed && failure.detail.value() == "input.source_contract"

    @JvmStatic
    fun isScratchResourceFailure(failure: Throwable): Boolean = failure is ScratchResourceFailed

    @JvmStatic
    fun planAnalysis(request: AnalysisRequest, inputs: List<KernelInput>): AnalysisPlanOwner =
        planAnalysis(request, inputs, ScratchImageFaults.NONE)

    @JvmStatic
    fun planAnalysis(request: AnalysisRequest, inputs: List<KernelInput>,
        faults: ScratchImageFaults): AnalysisPlanOwner {
        val imagePreparer = ImagePreparer { reader, kind, checkpoint, scratchFaults ->
            val owner = prepareImage(reader, kind, checkpoint, scratchFaults)
            PreparedMaterial(owner, owner.view.terminal, owner.view.reason)
        }
        return AnalysisPlanOwner(AnalysisScope(request, inputs, faults, imagePreparer))
    }

    /** One analyzer root lease owner; the callback completes before cleanup. */
    @JvmStatic
    fun <T> withSource(source: ArtifactSource,
        action: BiFunction<Any, Any, T>): T {
        val checkpoint = OperationCheckpoint()
        val rootSource = ArtifactSource {
            try { source.openRead() } catch (unavailable: java.io.IOException) {
                object : ArtifactSource.ReadLease {
                    override fun size(): Long = 1L
                    override fun readFully(offset: Long, length: Int): ByteChunk =
                        throw java.io.IOException("root source could not be opened", unavailable)
                    override fun close() {}
                }
            }
        }
        return SourceReader.use(rootSource, checkpoint, cleanupFailureDominates = true) { reader ->
            action.apply(reader, checkpoint)
        }
    }

    /** Prepares one reusable Image child while leaving the root lease owned by the caller. */
    @JvmStatic
    fun prepareImage(reader: Any, kind: SourceKind,
        checkpoint: Any): PreparedImageOwner = prepareImage(reader, kind, checkpoint,
        ScratchImageFaults.NONE)

    /** Internal fault seam used by the analyzer owner lifecycle tests. */
    @JvmStatic
    internal fun prepareImage(reader: Any, kind: SourceKind,
        checkpoint: Any, faults: ScratchImageFaults): PreparedImageOwner {
        val sourceReader = reader as SourceReader
        val operationCheckpoint = checkpoint as OperationCheckpoint
        val prepared = SymbolImageAccess.prepareStreaming(sourceReader, kind, operationCheckpoint,
            faults, classifyScratchFailures = true)
        val view = when (val access = prepared.access) {
            is PreparedSymbolAccess.Invalid -> MaterialView(null, kind, access.format,
                sourceReader.size, access.steps, terminal = access.state, reason = access.reason)
            is PreparedSymbolAccess.Ready -> MaterialView(access.reader, kind, access.format,
                sourceReader.size, access.steps, access.declaredSize, access.endianness)
        }
        return PreparedImageOwner(view, prepared)
    }

    @JvmStatic
    fun convertBtfBorrowed(reader: Any, kind: SourceKind, target: BtfTarget,
        checkpoint: Any, preparedImage: PreparedImageOwner?): BtfConversionOutcome =
        ExtractionCoordinator.convert(reader as SourceReader, kind, target, StandardLimits.btfCompact,
            checkpoint as OperationCheckpoint, preparedImage?.view)

    @JvmStatic
    fun extractSymbolsBorrowed(request: ExtractionRequestSet, input: SymbolInput,
        reader: Any?, preparedImage: PreparedImageOwner?,
        checkpoint: Any): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extractBorrowed(request, input, reader as SourceReader?,
            preparedImage?.view, StandardLimits.btf, checkpoint as OperationCheckpoint)

    @JvmStatic
    fun extractStaticDataBorrowed(request: ExtractionRequestSet,
        input: StaticDataInput.AndroidBootWithFacts, preparedImage: PreparedImageOwner,
        checkpoint: Any): ExtractionOutcome<ProviderReport> =
        StaticDataExtractionCoordinator.extractBorrowed(request, input, preparedImage.view,
            StandardLimits.btfCompact, checkpoint as OperationCheckpoint)

    @JvmStatic
    fun convertBtf(source: ArtifactSource?, kind: SourceKind, target: BtfTarget?): BtfConversionOutcome =
        ExtractionCoordinator.convert(source, kind, target, StandardLimits.btfCompact)

    @JvmStatic
    fun extractBtf(request: ExtractionRequestSet?, materials: List<BtfMaterial>?): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractBtf(request, materials, StandardLimits.btfCompact)

    @JvmStatic
    fun extractRawBtf(request: ExtractionRequestSet?, raw: BtfInput.Raw): ExtractionOutcome<ProviderReport> =
        when (val converted = ExtractionCoordinator.convert(raw.source(), SourceKind.RAW_BTF,
            raw.target(), StandardLimits.btfCompact)) {
            is BtfConversionOutcome.Completed ->
                ExtractionCoordinator.extractBtf(request, listOf(converted.material()), StandardLimits.btfCompact)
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
    fun extractSymbols(request: ExtractionRequestSet?, input: SymbolInput?): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extract(request, input, StandardLimits.btf)

    @JvmStatic
    fun scanSymbols(input: SymbolInput, selection: SymbolSelection,
        sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        SymbolScanCoordinator.scan(input, selection, sink)

    @JvmStatic
    fun extractStaticData(request: ExtractionRequestSet?, input: StaticDataInput?): ExtractionOutcome<ProviderReport> =
        StaticDataExtractionCoordinator.extract(request, input, StandardLimits.btfCompact)

    @JvmStatic
    fun scanCode(input: CodeInput, range: CodeRange, factory: Aarch64Decoder.Factory,
        sink: KernelRecordSink): ExtractionOutcome<CodeScanSummary> =
        CodeScanCoordinator.scan(input, range, factory, sink)

}

/** Engine-only owner pairing a borrowable view with its cleanup resource. */
class PreparedImageOwner internal constructor(
    internal val view: MaterialView,
    private val prepared: OwnedPreparedSymbolAccess,
) : AutoCloseable {
    override fun close() = prepared.close()
}

/** Private analyzer view over the query and material graphs. */
class AnalysisPlanOwner internal constructor(private val scope: AnalysisScope) {
    val plannedRequest: AnalysisRequest get() = scope.factGraph.plannedRequest
    val factGraph get() = scope.factGraph
    fun <T> withOpenRoots(action: Function<List<RootMaterial>, T>): T =
        scope.materialGraph.withOpenRoots({ source, callback -> EngineBridge.withSource(source, callback) }, action)
}
