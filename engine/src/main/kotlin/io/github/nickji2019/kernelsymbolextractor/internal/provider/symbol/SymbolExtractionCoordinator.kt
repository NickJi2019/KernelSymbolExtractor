/*
 * Coordinates symbol extraction from direct text, ELF, or prepared kernel-image inputs.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.MergeValidationBridge
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfSymbolCompanion
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.KernelImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.PreparedImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.*
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/**
 * Validates symbol requests, selects the parser for each input, and delegates evidence
 * construction.
 */
internal object SymbolExtractionCoordinator {
    /** Discover once under the worker borrow and project each physical table independently. */
    fun extractOwnedImage(
        request: ExtractionRequestSet,
        image: Arm64Image,
        borrow: PreparedResourcesAccess.CallBorrow,
        emit: java.util.function.Consumer<ExtractionOutcome<ProviderReport>>
    ) {
        val probes = RequestValidator.expected(request, ProviderKind.SYMBOL)
        if (probes.isEmpty() || image.declaredImageSize().toBits() == 0L) {
            emit.accept(extractPrepared(request, image, borrow))
            return
        }
        val exact = SymbolQueryCollector(probes.map { it.probe }, AddressSpace.STATIC_VIRTUAL, null).exactNamesOnly
        val origin = image.origin()
        val checkpoint = OperationCheckpoint()
        val view = EmbeddedImage(
            SourceReader.fromPrepared(borrow, image, checkpoint), image.size(),
            image.declaredImageSize().toBits(), image.endianness(), origin.format(), origin.steps())
        val index = try {
            EmbeddedKallsymsParser.locate(view, origin.sourceKind(), checkpoint, exact)
        } catch (failure: Exception) {
            // Required discovery failures must not become optional missing-source observations.
            if (failure is OperationStop || Thread.currentThread().isInterrupted)
                throw AnalyzerOutcomeException(
                    ExtractionOutcome.Cancelled<ProviderReport>(CancellationReason.CALLER_REQUEST))
            val reason = when (failure) {
                is SymbolAllocationFailure -> "resource.allocation_failed"
                is OptionalReadFailed, is java.io.IOException -> "resource.read_failed"
                is InputFailed -> when {
                    failure.detail.value().startsWith("scratch.") -> "resource.scratch_failed"
                    failure.detail.value() == "input.source_contract" -> "input.source_contract"
                    else -> "resource.read_failed"
                }
                else -> "input.source_contract"
            }
            val stage = if (reason == "input.source_contract") FailureStage.COORDINATION else FailureStage.RESOURCE
            val code = StableCode(reason)
            throw AnalyzerOutcomeException(
                ExtractionOutcome.Failed<ProviderReport>(stage, ExtractionFailure(code, code)))
        }
        if (index.locations.size <= 1) {
            // An empty index carries the negative result. Never fall back to a second scan.
            emit.accept(extractPrepared(request, image, borrow, index))
        } else {
            for (location in index.locations)
                emit.accept(extractPrepared(request, image, borrow, index.copy(locations = listOf(location))))
        }
    }

    /**
     * Extracts symbols from a prepared resource through a borrowed reader and optional prepared
     * tables.
     */
    fun extractPrepared(
        request: ExtractionRequestSet?,
        resource: KernelResource,
        admittedBorrow: PreparedResourcesAccess.CallBorrow? = null,
        discovered: PreparedKallsymsIndex? = null
    ): ExtractionOutcome<ProviderReport> {
        if (request == null ||
            resource !is SymbolText &&
                resource !is ElfSymbolTable &&
                resource !is Arm64Image &&
                resource !is EmbeddedKallsymsTable)
            return rejected("symbol.input_invalid")
        val checkpoint = OperationCheckpoint()
        try {
            checkpoint.check()
        } catch (stopped: OperationStop) {
            return ExtractionOutcome.Cancelled(stopped.reason)
        }
        val limits =
            limitsFor(io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits.btf)
        RequestValidator.validate(request, limits)?.let {
            return rejected(it.value())
        }
        if (RequestValidator.expected(request, ProviderKind.SYMBOL).isEmpty())
            return rejected("provider.no_requested_probes")
        val borrow =
            admittedBorrow
                ?: try {
                    PreparedResourcesAccess.borrow(listOf(resource))
                } catch (_: IllegalStateException) {
                    return ExtractionOutcome.Rejected(
                        RejectionStage.INPUT_ACQUISITION,
                        ExtractionFailure(
                            StableCode("input.invalid"), StableCode("resource.closed")))
                } catch (_: IllegalArgumentException) {
                    return rejected("symbol.input_invalid")
                }
        try {
            val origin = resource.origin()
            val reader = SourceReader.fromPrepared(borrow, resource, checkpoint)
            val input =
                when (resource) {
                    is SymbolText ->
                        when (origin.sourceKind()) {
                            SourceKind.SYSTEM_MAP -> SymbolInput.SystemMap(origin.root())
                            SourceKind.KALLSYMS_TEXT ->
                                SymbolInput.KallsymsText(origin.root(), resource.addressSpace())
                            SourceKind.PROC_KALLSYMS -> SymbolInput.ProcKallsyms(origin.root())
                            else -> return rejected("symbol.input_invalid")
                        }

                    is ElfSymbolTable -> SymbolInput.Vmlinux(origin.root())
                    is Arm64Image,
                    is EmbeddedKallsymsTable ->
                        when (origin.sourceKind()) {
                            SourceKind.ANDROID_BOOT -> SymbolInput.AndroidBoot(origin.root())
                            SourceKind.ARM64_IMAGE -> SymbolInput.Arm64Image(origin.root())
                            else -> return rejected("symbol.input_invalid")
                        }

                    else -> return rejected("symbol.input_invalid")
                }
            val rootSize = borrow.rootSourceSize(resource)
            val preparedImage =
                resource as? Arm64Image ?: (resource as? EmbeddedKallsymsTable)?.image()
            val view =
                preparedImage?.let {
                    val declaredImageSize = it.declaredImageSize()?.toBits() ?: it.size()
                    val imageSizeUnavailable = it.declaredImageSize()?.toBits() == 0L
                    MaterialView(
                        reader,
                        origin.sourceKind(),
                        origin.format(),
                        rootSize,
                        origin.steps(),
                        declaredImageSize,
                        it.endianness(),
                        terminal =
                            if (imageSizeUnavailable) SourceState.FORMAT_UNSUPPORTED
                            else SourceState.READY,
                        reason = if (imageSizeUnavailable) "symbol.image_size_unavailable" else "")
                }
            return extractBorrowed(
                request,
                input,
                reader,
                view,
                io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits.btf,
                checkpoint,
                preparedElfTable = resource as? ElfSymbolTable,
                preparedBorrow = borrow,
                reportedSourceSize = rootSize,
                preparedFormat = origin.format(),
                preparedSteps = origin.steps(),
                preparedImage = preparedImage,
                preparedEmbeddedTable = resource as? EmbeddedKallsymsTable,
                discovered = discovered)
        } catch (_: OutOfMemoryError) {
            if (Thread.currentThread().isInterrupted)
                return ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            return ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.allocation_failed")))
        } finally {
            if (admittedBorrow == null) borrow.close()
        }
    }

    /**
     * Extracts requested symbols from a symbol input, handling source access, parsing,
     * cancellation, and provider validation.
     */
    fun extract(
        request: ExtractionRequestSet?,
        input: SymbolInput?,
        limits: ExtractionLimits,
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || input == null) return rejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            val effectiveLimits = limitsFor(limits)
            RequestValidator.validate(request, effectiveLimits)?.let {
                return rejected(it.value())
            }
            val probes = RequestValidator.expected(request, ProviderKind.SYMBOL)
            if (probes.isEmpty()) return rejected("provider.no_requested_probes")
            val kind =
                when (input) {
                    is SymbolInput.SystemMap -> SourceKind.SYSTEM_MAP
                    is SymbolInput.KallsymsText -> SourceKind.KALLSYMS_TEXT
                    is SymbolInput.ProcKallsyms -> SourceKind.PROC_KALLSYMS
                    is SymbolInput.AndroidBoot -> SourceKind.ANDROID_BOOT
                    is SymbolInput.Arm64Image -> SourceKind.ARM64_IMAGE
                    is SymbolInput.Vmlinux -> SourceKind.ELF_VMLINUX
                }
            val space =
                when (input) {
                    is SymbolInput.ProcKallsyms -> AddressSpace.RUNTIME_VIRTUAL
                    is SymbolInput.KallsymsText -> input.declaredSpace()
                    else -> AddressSpace.STATIC_VIRTUAL
                }
            var knownSize: Long? = null
            var detected = DetectedFormat.UNKNOWN
            var steps: List<ArtifactConversionStep> = emptyList()
            val data =
                try {
                    SourceReader.use(
                        input.source(),
                        checkpoint,
                        classifyAccessDenial = true,
                        cleanupFailureDominates = true) { source ->
                            knownSize = source.size
                            if (source.size == 0L)
                                return@use SymbolSourceData(
                                    SourceState.EMPTY,
                                    "input.empty",
                                    DetectedFormat.UNKNOWN,
                                    0,
                                    kind,
                                    space)
                            when (input) {
                                is SymbolInput.SystemMap,
                                is SymbolInput.KallsymsText,
                                is SymbolInput.ProcKallsyms -> {
                                    val anchorScan =
                                        textAnchorIfNeeded(probes, source, checkpoint) { accept ->
                                            TextSymbolParser.walkStreaming(
                                                source, kind, space, checkpoint, accept)
                                        }
                                    if (anchorScan.terminal != null) {
                                        detected = anchorScan.terminal.format
                                        anchorScan.terminal
                                    } else {
                                        val collector =
                                            SymbolQueryCollector(
                                                probes.map { it.probe }, space, anchorScan.anchor)
                                        val parsed =
                                            TextSymbolParser.walkStreaming(
                                                    source,
                                                    kind,
                                                    space,
                                                    checkpoint,
                                                    collector::accept)
                                                .copy(entries = collector.entries())
                                        detected = parsed.format
                                        parsed
                                    }
                                }

                                is SymbolInput.Vmlinux -> {
                                    val anchorScan =
                                        textAnchorIfNeeded(probes, source, checkpoint) { accept ->
                                            ElfSymbolParser.walkStreaming(
                                                source, checkpoint, accept)
                                        }
                                    if (anchorScan.terminal != null) {
                                        detected = anchorScan.terminal.format
                                        anchorScan.terminal
                                    } else {
                                        val collector =
                                            SymbolQueryCollector(
                                                probes.map { it.probe }, space, anchorScan.anchor)
                                        val parsed =
                                            ElfSymbolParser.walkStreaming(
                                                    source, checkpoint, collector::accept)
                                                .copy(entries = collector.entries())
                                        detected = parsed.format
                                        parsed
                                    }
                                }

                                is SymbolInput.AndroidBoot,
                                is SymbolInput.Arm64Image -> {
                                    KernelImageAccess.useStreaming(
                                        source,
                                        kind,
                                        checkpoint,
                                        scratchFaults,
                                        classifyScratchFailures = true) { prepared ->
                                            when (prepared) {
                                                is PreparedImageAccess.Invalid ->
                                                    SymbolSourceData(
                                                        prepared.state,
                                                        prepared.reason,
                                                        prepared.format,
                                                        source.size,
                                                        kind,
                                                        space,
                                                        steps = prepared.steps)

                                                is PreparedImageAccess.Ready -> {
                                                    detected = prepared.format
                                                    steps = prepared.steps
                                                    val image =
                                                        EmbeddedImage(
                                                            prepared.reader,
                                                            prepared.size,
                                                            prepared.declaredSize,
                                                            prepared.endianness,
                                                            prepared.format,
                                                            prepared.steps)
                                                    val collector =
                                                        SymbolQueryCollector(
                                                            probes.map { it.probe }, space, null)
                                                    EmbeddedKallsymsParser.walkTokenStreaming(
                                                            image,
                                                            kind,
                                                            checkpoint,
                                                            collector::accept,
                                                            onValidatedTextAnchor =
                                                                collector::setTextAnchor)
                                                        .copy(
                                                            sourceSize = source.size,
                                                            entries = collector.entries())
                                                }
                                            }
                                        }
                                }
                            }
                        }
                } catch (_: OptionalOpenFailed) {
                    SymbolSourceData(
                        SourceState.READ_FAILED, "input.open_failed", detected, null, kind, space)
                } catch (_: OptionalReadFailed) {
                    checkpoint.check()
                    SymbolSourceData(
                        SourceState.READ_FAILED,
                        "input.read_failed",
                        detected,
                        knownSize,
                        kind,
                        space,
                        steps = steps)
                } catch (_: OptionalAccessDenied) {
                    checkpoint.check()
                    SymbolSourceData(
                        SourceState.DENIED,
                        "input.denied",
                        detected,
                        knownSize,
                        kind,
                        space,
                        steps = steps)
                } catch (problem: SymbolProblem) {
                    SymbolSourceData(
                        problem.state,
                        problem.reason,
                        detected,
                        knownSize,
                        kind,
                        space,
                        steps = steps)
                }
            checkpoint.check()
            val built = producer()
            val provider =
                SymbolEvidenceProvider.collect(data, probes, effectiveLimits, checkpoint, built)
            if (!MergeValidationBridge.validateProvider(request, provider))
                rejected("provider.contract_violation")
            else ExtractionOutcome.Completed(provider)
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
        } catch (_: InputCleanupFailed) {
            failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: ScratchResourceFailed) {
            failed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (failure: InputFailed) {
            failed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: SymbolAllocationFailure) {
            ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.allocation_failed")))
        } catch (_: OutOfMemoryError) {
            ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.allocation_failed")))
        } catch (_: EvidenceReconciler.LimitExceeded) {
            rejected("object.limit")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
            }
            failed(FailureStage.INTERNAL_INVARIANT, "symbol.exception")
        }
    }

    /** Synchronous extraction over an explicitly borrowed prepared image view. */
    fun extractBorrowed(
        request: ExtractionRequestSet?,
        input: SymbolInput?,
        reader: SourceReader?,
        view: MaterialView?,
        limits: ExtractionLimits,
        operationCheckpoint: OperationCheckpoint = OperationCheckpoint(),
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
        preparedElfTable: ElfSymbolTable? = null,
        preparedBorrow: PreparedResourcesAccess.CallBorrow? = null,
        reportedSourceSize: Long? = null,
        preparedFormat: DetectedFormat? = null,
        preparedSteps: List<ArtifactConversionStep>? = null,
        preparedImage: Arm64Image? = null,
        preparedEmbeddedTable: EmbeddedKallsymsTable? = null,
        discovered: PreparedKallsymsIndex? = null,
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || input == null) return rejected("object.null")
        val checkpoint = operationCheckpoint
        return try {
            checkpoint.check()
            val effectiveLimits = limitsFor(limits)
            RequestValidator.validate(request, effectiveLimits)?.let {
                return rejected(it.value())
            }
            val probes = RequestValidator.expected(request, ProviderKind.SYMBOL)
            if (probes.isEmpty()) return rejected("provider.no_requested_probes")
            val kind =
                when (input) {
                    is SymbolInput.SystemMap -> SourceKind.SYSTEM_MAP
                    is SymbolInput.KallsymsText -> SourceKind.KALLSYMS_TEXT
                    is SymbolInput.ProcKallsyms -> SourceKind.PROC_KALLSYMS
                    is SymbolInput.AndroidBoot -> SourceKind.ANDROID_BOOT
                    is SymbolInput.Arm64Image -> SourceKind.ARM64_IMAGE
                    is SymbolInput.Vmlinux -> SourceKind.ELF_VMLINUX
                }
            val space =
                when (input) {
                    is SymbolInput.ProcKallsyms -> AddressSpace.RUNTIME_VIRTUAL
                    is SymbolInput.KallsymsText -> input.declaredSpace()
                    else -> AddressSpace.STATIC_VIRTUAL
                }
            val imageInput = input is SymbolInput.AndroidBoot || input is SymbolInput.Arm64Image
            if (imageInput && (view == null || view.sourceKind != kind))
                return rejected("input.borrowed_view_invalid")
            if (!imageInput && reader == null) return rejected("input.borrowed_reader_invalid")
            var detected = view?.rootFormat ?: DetectedFormat.UNKNOWN
            var steps = view?.steps ?: emptyList()
            var knownSize = view?.sourceSize
            val data =
                when {
                    imageInput && view!!.terminal != SourceState.READY ->
                        SymbolSourceData(
                            view.terminal,
                            view.reason,
                            view.rootFormat,
                            view.sourceSize,
                            kind,
                            space,
                            steps = view.steps)

                    imageInput && view!!.reader == null ->
                        return rejected("input.borrowed_view_invalid")
                    imageInput ->
                        try {
                            val imageReader = view!!.reader!!
                            val image =
                                EmbeddedImage(
                                    imageReader,
                                    imageReader.size,
                                    view.declaredImageSize ?: imageReader.size,
                                    view.endianness ?: Endianness.LITTLE,
                                    view.rootFormat,
                                    view.steps)
                            val collector =
                                SymbolQueryCollector(probes.map { it.probe }, space, null)
                            val parsed =
                                when {
                                    discovered != null ->
                                        EmbeddedKallsymsParser.walkIndex(
                                            discovered, image, kind, checkpoint, collector::accept,
                                            null, collector::setTextAnchor, collector.exactNamesOnly)

                                    preparedEmbeddedTable != null ->
                                        EmbeddedKallsymsParser.walkTable(
                                            preparedEmbeddedTable,
                                            image,
                                            kind,
                                            checkpoint,
                                            collector::accept,
                                            onValidatedTextAnchor = collector::setTextAnchor,
                                            exactNames = collector.exactNamesOnly)

                                    preparedImage != null ->
                                        EmbeddedKallsymsParser.walkPrepared(
                                            preparedImage,
                                            image,
                                            kind,
                                            checkpoint,
                                            collector::accept,
                                            onValidatedTextAnchor = collector::setTextAnchor,
                                            exactNames = collector.exactNamesOnly)

                                    else ->
                                        EmbeddedKallsymsParser.walkTokenStreaming(
                                            image,
                                            kind,
                                            checkpoint,
                                            collector::accept,
                                            onValidatedTextAnchor = collector::setTextAnchor)
                                }
                            parsed.copy(sourceSize = view.sourceSize, entries = collector.entries())
                        } catch (problem: SymbolProblem) {
                            SymbolSourceData(
                                problem.state,
                                problem.reason,
                                detected,
                                knownSize,
                                kind,
                                space,
                                steps = steps)
                        } catch (_: OptionalReadFailed) {
                            checkpoint.check()
                            SymbolSourceData(
                                SourceState.READ_FAILED,
                                "input.read_failed",
                                detected,
                                knownSize,
                                kind,
                                space,
                                steps = steps)
                        } catch (_: OptionalAccessDenied) {
                            checkpoint.check()
                            SymbolSourceData(
                                SourceState.DENIED,
                                "input.denied",
                                detected,
                                knownSize,
                                kind,
                                space,
                                steps = steps)
                        }

                    else -> {
                        val source = reader!!
                        knownSize = source.size
                        if (source.size == 0L)
                            SymbolSourceData(
                                SourceState.EMPTY,
                                "input.empty",
                                DetectedFormat.UNKNOWN,
                                0,
                                kind,
                                space)
                        else
                            try {
                                when (input) {
                                    is SymbolInput.SystemMap,
                                    is SymbolInput.KallsymsText,
                                    is SymbolInput.ProcKallsyms -> {
                                        val anchorScan =
                                            textAnchorIfNeeded(probes, source, checkpoint) { accept
                                                ->
                                                TextSymbolParser.walkStreaming(
                                                    source, kind, space, checkpoint, accept)
                                            }
                                        if (anchorScan.terminal != null) {
                                            detected = anchorScan.terminal.format
                                            anchorScan.terminal
                                        } else {
                                            val collector =
                                                SymbolQueryCollector(
                                                    probes.map { it.probe },
                                                    space,
                                                    anchorScan.anchor)
                                            val parsed =
                                                TextSymbolParser.walkStreaming(
                                                        source,
                                                        kind,
                                                        space,
                                                        checkpoint,
                                                        collector::accept)
                                                    .copy(entries = collector.entries())
                                            detected = parsed.format
                                            parsed
                                        }
                                    }

                                    is SymbolInput.Vmlinux -> {
                                        val walk: ((SymbolEntry) -> Unit) -> SymbolSourceData =
                                            { accept ->
                                                if (preparedElfTable != null &&
                                                    preparedBorrow != null)
                                                    ElfSymbolParser.walkPrepared(
                                                        source,
                                                        preparedElfTable,
                                                        preparedBorrow.elfSymbolTableSupport(
                                                            preparedElfTable) as ElfSymbolCompanion,
                                                        preparedBorrow,
                                                        checkpoint,
                                                        accept)
                                                else
                                                    ElfSymbolParser.walkStreaming(
                                                        source, checkpoint, accept)
                                            }
                                        val anchorScan =
                                            textAnchorIfNeeded(probes, source, checkpoint) { accept
                                                ->
                                                walk(accept)
                                            }
                                        if (anchorScan.terminal != null) {
                                            detected = anchorScan.terminal.format
                                            anchorScan.terminal
                                        } else {
                                            val collector =
                                                SymbolQueryCollector(
                                                    probes.map { it.probe },
                                                    space,
                                                    anchorScan.anchor)
                                            val parsed =
                                                walk(collector::accept)
                                                    .copy(entries = collector.entries())
                                            detected = parsed.format
                                            parsed
                                        }
                                    }
                                }
                            } catch (problem: SymbolProblem) {
                                SymbolSourceData(
                                    problem.state,
                                    problem.reason,
                                    detected,
                                    knownSize,
                                    kind,
                                    space,
                                    steps = steps)
                            } catch (_: OptionalReadFailed) {
                                checkpoint.check()
                                SymbolSourceData(
                                    SourceState.READ_FAILED,
                                    "input.read_failed",
                                    detected,
                                    knownSize,
                                    kind,
                                    space,
                                    steps = steps)
                            } catch (_: OptionalAccessDenied) {
                                checkpoint.check()
                                SymbolSourceData(
                                    SourceState.DENIED,
                                    "input.denied",
                                    detected,
                                    knownSize,
                                    kind,
                                    space,
                                    steps = steps)
                            }
                    }
                }
            checkpoint.check()
            val projectedData =
                data.copy(
                    sourceSize = reportedSourceSize ?: data.sourceSize,
                    format = preparedFormat ?: data.format,
                    steps = preparedSteps ?: data.steps)
            val provider =
                SymbolEvidenceProvider.collect(
                    projectedData, probes, effectiveLimits, checkpoint, producer())
            if (!MergeValidationBridge.validateProvider(request, provider))
                rejected("provider.contract_violation")
            else ExtractionOutcome.Completed(provider)
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
        } catch (_: ScratchResourceFailed) {
            failed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (failure: InputFailed) {
            failed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: SymbolAllocationFailure) {
            ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.allocation_failed")))
        } catch (_: OutOfMemoryError) {
            ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.allocation_failed")))
        } catch (_: EvidenceReconciler.LimitExceeded) {
            rejected("object.limit")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
            }
            failed(FailureStage.INTERNAL_INVARIANT, "symbol.exception")
        }
    }

    /**
     * Carries a discovered `_text` anchor or the terminal parse result when anchor discovery cannot
     * complete.
     */
    private data class AnchorScan(val anchor: Long?, val terminal: SymbolSourceData? = null)

    /**
     * Scans a source for a unique nonzero `_text` symbol when a text-relative probe needs an
     * anchor.
     */
    private fun textAnchorIfNeeded(
        probes: List<RequestedProbe>,
        source: SourceReader,
        checkpoint: OperationCheckpoint,
        walk: ((SymbolEntry) -> Unit) -> SymbolSourceData
    ): AnchorScan {
        if (probes.none { requested ->
            when (val probe = requested.probe) {
                is ProbeSpec.SymbolNeighbor -> probe.space() == AddressSpace.TEXT_RELATIVE
                is ProbeSpec.SymbolAddress -> probe.requestedSpace() == AddressSpace.TEXT_RELATIVE
                else -> false
            }
        })
            return AnchorScan(null)
        var anchor: Long? = null
        var conflicting = false
        val first = walk { entry ->
            if (entry.name == "_text" && !entry.absolute && entry.address != 0L) {
                if (anchor == null) anchor = entry.address
                else if (anchor != entry.address) conflicting = true
            }
        }
        checkpoint.check()
        if (first.state != SourceState.READY) return AnchorScan(null, first)
        return AnchorScan(if (conflicting) null else anchor)
    }

    /**
     * Returns limits adjusted for the symbol coordinator's own candidate and evidence accounting.
     */
    private fun limitsFor(limits: ExtractionLimits): ExtractionLimits =
        limits.copy(
            maxFactsValue = Int.MAX_VALUE,
            maxProbesPerFactValue = Int.MAX_VALUE,
            maxEvidenceDependenciesValue = Int.MAX_VALUE,
            maxCandidatesPerFactValue = Int.MAX_VALUE,
            maxProviderObservationsValue = Long.MAX_VALUE,
        )

    /** Builds a request-validation rejection with the supplied stable reason. */
    private fun rejected(detail: String) =
        ExtractionOutcome.Rejected<ProviderReport>(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /** Builds a failed symbol-extraction outcome for the supplied failure stage and reason. */
    private fun failed(stage: FailureStage, detail: String) =
        ExtractionOutcome.Failed<ProviderReport>(
            stage, ExtractionFailure(StableCode("input.failed"), StableCode(detail)))
}
