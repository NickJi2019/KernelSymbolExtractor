/*
 * Implements the internal JVM entry points used by platform hosts to prepare kernel artifacts and
 * run extraction or scan operations.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.bridge

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.input.DirectResourceFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.discoverImageSymbols
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.BtfScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.DeviceTreeScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata.StaticDataExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol.SymbolExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol.SymbolScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.nio.ByteBuffer

/** Exposes stable JVM-callable entry points for preparation, extraction, and streaming scans. */
@InternalEngineApi
object EngineBridge {
    /** Entry binding shared by the CLI and high-level Java calls. */
    @JvmStatic
    @JvmName("prepareSelected")
    internal fun prepareSelected(
        selection: PreparedSelection, index: Int, source: KernelSource
    ): PreparationOutcome = selection.prepare(index, source)

    @JvmStatic
    fun extractOwnedSymbols(
        request: ExtractionRequestSet,
        image: Arm64Image,
        borrow: PreparedResourcesAccess.CallBorrow,
        emit: java.util.function.Consumer<ExtractionOutcome<ProviderReport>>
    ) = SymbolExtractionCoordinator.extractOwnedImage(request, image, borrow, emit)

    /** Prepares resources from a kernel source using default fault hooks. */
    @JvmStatic
    fun prepareResources(source: KernelSource?): PreparationOutcome =
        prepareResources(source, ScratchImageFaults.NONE, DirectResourceFaults.NONE)

    /** Prepares resources from a kernel source with scratch-image fault hooks. */
    @JvmStatic
    fun prepareResources(
        source: KernelSource?,
        scratchFaults: ScratchImageFaults
    ): PreparationOutcome = prepareResources(source, scratchFaults, DirectResourceFaults.NONE)

    /** Prepares resources using the supplied scratch and direct-resource fault hooks. */
    @JvmStatic
    internal fun prepareResources(
        source: KernelSource?,
        scratchFaults: ScratchImageFaults,
        directFaults: DirectResourceFaults
    ): PreparationOutcome =
        prepareResources(source, scratchFaults, directFaults, ::discoverImageSymbols)

    /** Run selected discovery before publishing the owner. A null selection prepares only the Image. */
    @JvmSynthetic
    internal fun prepareResources(
        source: KernelSource?,
        scratchFaults: ScratchImageFaults,
        directFaults: DirectResourceFaults,
        discoverImage: ((PreparedResources, Arm64Image, OperationCheckpoint) -> Unit)?
    ): PreparationOutcome =
        ResourcePreparation.prepareResources(source, scratchFaults, directFaults, discoverImage, null, null)

    /** Returns whether a failure represents resource cleanup failure. */
    @JvmStatic fun isCleanupFailure(failure: Throwable): Boolean = PreparedAnalysis.isCleanupFailure(failure)

    /** Returns whether a failure represents a source contract violation. */
    @JvmStatic
    fun isSourceContractFailure(failure: Throwable): Boolean =
        PreparedAnalysis.isSourceContractFailure(failure)

    /** Returns whether a failure represents scratch-resource construction or access failure. */
    @JvmStatic
    fun isScratchResourceFailure(failure: Throwable): Boolean = PreparedAnalysis.isScratchResourceFailure(failure)

    /** Plans hidden facts without caller-supplied rules. */
    @JvmStatic
    fun planPreparedAnalysis(request: AnalysisRequest): FactDependencyGraph =
        PreparedAnalysis.planPreparedAnalysis(request)

    /** Includes explicit code-rule dependencies in the prepared plan. */
    @JvmStatic
    fun planPreparedAnalysis(request: AnalysisRequest, rules: CodeRuleSet): FactDependencyGraph =
        PreparedAnalysis.planPreparedAnalysis(request, rules)

    /**
     * Extracts prepared static data using the supplied typed request, image, and resource borrow.
     */
    @JvmStatic
    fun extractPreparedStaticData(
        request: ExtractionRequestSet,
        typedRequest: AnalysisRequest,
        input: StaticDataInput.AndroidBootWithFacts,
        image: Arm64Image,
        borrow: PreparedResourcesAccess.CallBorrow?
    ): ExtractionOutcome<ProviderReport> {
        val reader =
            borrow?.let { admitted ->
                object : BoundedReader {
                    override val size: Long = image.size()

                    /**
                     * Reads an admitted range from the prepared image through the bounded resource
                     * access.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer =
                        admitted.readFully(image, offset, length)
                }
            }
        val view =
            MaterialView(
                reader,
                image.origin().sourceKind(),
                image.origin().format(),
                borrow?.rootSourceSize(image) ?: 0L,
                image.origin().steps(),
                image.declaredImageSize().toBits(),
                image.endianness(),
                if (borrow == null) SourceState.NOT_OPENED else SourceState.READY,
                if (borrow == null) "static.not_opened" else "provider.completed")
        return StaticDataExtractionCoordinator.extractPreparedBorrowed(
            request, input, typedRequest, view, StandardLimits.btfCompact)
    }

    /** Converts a source artifact into BTF material for the requested source kind and target. */
    @JvmStatic
    fun convertBtf(
        source: KernelSource?,
        kind: SourceKind,
        target: BtfTarget?
    ): BtfConversionOutcome =
        ExtractionCoordinator.convert(source, kind, target, StandardLimits.btfCompact)

    /** Extracts requested facts from already converted BTF materials. */
    @JvmStatic
    fun extractBtf(
        request: ExtractionRequestSet?,
        materials: List<BtfMaterial>?
    ): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractBtf(request, materials, StandardLimits.btfCompact)

    /** Extracts requested facts directly from prepared kernel resources. */
    @JvmStatic
    fun extractPreparedBtf(
        request: ExtractionRequestSet?,
        resources: List<KernelResource>?
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || resources == null)
            return ExtractionOutcome.Rejected(
                RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("object.null")))
        if (Thread.currentThread().isInterrupted)
            return ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
        val snapshot =
            try {
                java.util.List.copyOf(resources)
            } catch (_: Exception) {
                return ExtractionOutcome.Rejected(
                    RejectionStage.REQUEST_VALIDATION,
                    ExtractionFailure(StableCode("request.invalid"), StableCode("object.invalid")))
            }
        if (snapshot.isEmpty())
            return ExtractionOutcome.Rejected(
                RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("input.empty")))
        if (snapshot.any { it !is BtfTable && it !is Arm64Image })
            return ExtractionOutcome.Rejected(
                RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("btf.input_invalid")))
        val borrow =
            try {
                PreparedResourcesAccess.borrow(snapshot)
            } catch (_: IllegalStateException) {
                return ExtractionOutcome.Rejected(
                    RejectionStage.INPUT_ACQUISITION,
                    ExtractionFailure(StableCode("input.invalid"), StableCode("resource.closed")))
            } catch (_: IllegalArgumentException) {
                return ExtractionOutcome.Rejected(
                    RejectionStage.REQUEST_VALIDATION,
                    ExtractionFailure(
                        StableCode("request.invalid"), StableCode("btf.input_invalid")))
            }
        return try {
            ExtractionCoordinator.extractPreparedBtf(
                request, snapshot, borrow, StandardLimits.btfCompact)
        } finally {
            borrow.close()
        }
    }

    /** Extracts BTF facts from a prepared resource using a caller-owned borrow. */
    @JvmStatic
    fun extractPreparedBtfBorrowed(
        request: ExtractionRequestSet?,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow
    ): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractPreparedBtf(
            request, listOf(resource), borrow, StandardLimits.btfCompact)

    @JvmStatic
    @JvmName("extractRepeatedImage")
    internal fun extractRepeatedImage(
        request: ExtractionRequestSet,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow,
        discovery: ArtifactResolver.PreparedImageDiscovery
    ): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractPreparedBtf(
            request, listOf(resource), borrow, StandardLimits.btfCompact, discovery = discovery)

    /** Converts raw BTF input and extracts facts when conversion succeeds. */
    @JvmStatic
    fun extractRawBtf(
        request: ExtractionRequestSet?,
        raw: BtfInput.Raw
    ): ExtractionOutcome<ProviderReport> =
        when (val converted =
            ExtractionCoordinator.convert(
                raw.source(), SourceKind.RAW_BTF, raw.target(), StandardLimits.btfCompact)) {
            is BtfConversionOutcome.Completed ->
                ExtractionCoordinator.extractBtf(
                    request, listOf(converted.material()), StandardLimits.btfCompact)

            is BtfConversionOutcome.Rejected ->
                ExtractionOutcome.Rejected(converted.stage(), converted.failure())
            is BtfConversionOutcome.Failed ->
                ExtractionOutcome.Failed(converted.stage(), converted.failure())
            is BtfConversionOutcome.Cancelled -> ExtractionOutcome.Cancelled(converted.reason())
        }

    /** Streams requested records from raw BTF input to the supplied sink. */
    @JvmStatic
    fun scanRawBtf(
        request: AnalysisRequest?,
        raw: BtfInput.Raw,
        sink: KernelRecordSink
    ): ExtractionOutcome<AnalysisSummary> = BtfScanCoordinator.scan(request, raw, sink)

    /** Streams BTF records from an artifact source after conversion for the requested target. */
    @JvmStatic
    fun scanBtfSource(
        request: AnalysisRequest,
        source: KernelSource,
        kind: SourceKind,
        target: BtfTarget,
        sink: KernelRecordSink
    ): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink)

    /** Streams records from a prepared BTF resource using the supplied borrow and sink. */
    @JvmStatic
    fun scanPreparedBtf(
        request: AnalysisRequest,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow,
        sink: KernelRecordSink
    ): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanPrepared(request, resource, borrow, sink)

    /**
     * Streams prepared BTF records while injecting layout fault points for failure-path handling.
     */
    @JvmStatic
    fun scanPreparedBtfWithLayoutFaults(
        request: AnalysisRequest,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow,
        sink: KernelRecordSink,
        faults:
            io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore.Faults
    ): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanPrepared(request, resource, borrow, sink, faults)

    /**
     * Streams BTF records from a source while injecting layout fault points for failure-path
     * handling.
     */
    @JvmStatic
    fun scanBtfSourceWithLayoutFaults(
        request: AnalysisRequest,
        source: KernelSource,
        kind: SourceKind,
        target: BtfTarget,
        sink: KernelRecordSink,
        faults:
            io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore.Faults
    ): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink, layoutFaults = faults)

    /** Extracts requested symbols from the supplied symbol input. */
    @JvmStatic
    fun extractSymbols(
        request: ExtractionRequestSet?,
        input: SymbolInput?
    ): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extract(request, input, StandardLimits.btf)

    /** Extracts symbols directly from a prepared resource. */
    @JvmStatic
    fun extractPreparedSymbols(
        request: ExtractionRequestSet?,
        resource: KernelResource
    ): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extractPrepared(request, resource)

    /** Extracts symbols from a prepared resource through the supplied borrow. */
    @JvmStatic
    fun extractPreparedSymbols(
        request: ExtractionRequestSet?,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow
    ): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extractPrepared(request, resource, borrow)

    /** Streams selected symbols from the supplied input to the sink. */
    @JvmStatic
    fun scanSymbols(
        input: SymbolInput,
        selection: SymbolSelection,
        sink: KernelRecordSink
    ): ExtractionOutcome<AnalysisSummary> = SymbolScanCoordinator.scan(input, selection, sink)

    /** Streams selected symbols from a prepared resource using the supplied borrow and sink. */
    @JvmStatic
    fun scanPreparedSymbols(
        resource: KernelResource,
        selection: SymbolSelection,
        sink: KernelRecordSink,
        borrow: PreparedResourcesAccess.CallBorrow
    ): ExtractionOutcome<AnalysisSummary> =
        SymbolScanCoordinator.scanPrepared(resource, selection, sink, borrow)

    /** Streams device-tree records from legacy views and kernel inputs to the sink. */
    @JvmStatic
    fun scanDeviceTreeLegacy(
        view: DeviceTreeView,
        inputs: List<KernelInput>,
        sink: DeviceTreeRecordSink
    ): ExtractionOutcome<AnalysisSummary> = DeviceTreeScanCoordinator.scan(view, inputs, sink)

    /** Streams records from a prepared base device tree without overlays. */
    @JvmStatic
    fun scanPreparedDeviceTree(
        base: FdtBlob?,
        sink: DeviceTreeRecordSink?
    ): ExtractionOutcome<AnalysisSummary> =
        DeviceTreeScanCoordinator.scanPrepared(base, null, false, sink)

    /** Creates a bounded reader for a prepared FDT blob under the supplied resource borrow. */
    @JvmStatic
    fun preparedFdtReader(blob: FdtBlob, borrow: PreparedResourcesAccess.CallBorrow): Any =
        SourceReader.fromPrepared(borrow, blob, OperationCheckpoint())

    /** Streams records from a prepared base and overlay collection to the sink. */
    @JvmStatic
    fun scanPreparedDeviceTree(
        base: FdtBlob?,
        overlays: List<FdtBlob>?,
        sink: DeviceTreeRecordSink?
    ): ExtractionOutcome<AnalysisSummary> =
        DeviceTreeScanCoordinator.scanPrepared(base, overlays, true, sink)

    /** Extracts requested static-data facts from the supplied input. */
    @JvmStatic
    fun extractStaticData(
        request: ExtractionRequestSet?,
        input: StaticDataInput?
    ): ExtractionOutcome<ProviderReport> =
        StaticDataExtractionCoordinator.extract(request, input, StandardLimits.btfCompact)
}
