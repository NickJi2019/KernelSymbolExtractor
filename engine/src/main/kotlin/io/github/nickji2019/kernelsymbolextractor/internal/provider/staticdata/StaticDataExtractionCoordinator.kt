/*
 * Builds static-data observations by validating BTF layouts and symbol addresses before decoding
 * initialized objects from a kernel image.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.MergeValidationBridge
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.KernelImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.PreparedImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** Consumes already verified BTF and Symbol reports, then reads one Image source. */
internal object StaticDataExtractionCoordinator {
    /**
     * Validates static-data requests and dependencies, then decodes requested initialized objects
     * from the input image.
     */
    fun extract(
        request: ExtractionRequestSet?,
        input: StaticDataInput?,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || input == null)
            return reject(RejectionStage.REQUEST_VALIDATION, "object.null")
        if (input !is StaticDataInput.AndroidBootWithFacts)
            return reject(RejectionStage.REQUEST_VALIDATION, "static.dependencies_required")
        return extractFacts(request, input, limits, producer, scratchFaults, null)
    }

    /** Analyzer-only borrow; the scope retains the Image owner until this call returns. */
    fun extractBorrowed(
        request: ExtractionRequestSet?,
        input: StaticDataInput.AndroidBootWithFacts?,
        view: MaterialView?,
        limits: ExtractionLimits,
        operationCheckpoint: OperationCheckpoint = OperationCheckpoint(),
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || input == null || view == null)
            return reject(RejectionStage.REQUEST_VALIDATION, "object.null")
        return extractFacts(
            request, input, limits, producer, ScratchImageFaults.NONE, view, operationCheckpoint)
    }

    /** Prepared-only branch keeps state keyed by the converted typed-query handle. */
    fun extractPreparedBorrowed(
        request: ExtractionRequestSet?,
        input: StaticDataInput.AndroidBootWithFacts?,
        typedRequest: AnalysisRequest?,
        view: MaterialView?,
        limits: ExtractionLimits,
        operationCheckpoint: OperationCheckpoint = OperationCheckpoint(),
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || input == null || typedRequest == null || view == null)
            return reject(RejectionStage.REQUEST_VALIDATION, "object.null")
        return extractFacts(
            request,
            input,
            limits,
            producer,
            ScratchImageFaults.NONE,
            view,
            operationCheckpoint,
            preparedHandleMode = true,
            typedRequest = typedRequest)
    }

    /**
     * Groups a struct layout, its resolved image-relative address, and the evidence supporting both
     * dependencies.
     */
    private data class FactDependency(
        val layout: LayoutType.StructType,
        val address: Long,
        val supports: List<SupportObservation>
    )

    /**
     * Carries the prepared image and successfully decoded initialized-object values with their
     * evidence locations.
     */
    private data class FactReady(
        val image: PreparedImageAccess.Ready,
        val effective: Long,
        val values: Map<Any, FactValue.InitializedObjectValue>,
        val locations: Map<Any, EvidenceLocation.InitializedObject>
    )

    /**
     * Resolves verified layout and symbol dependencies, opens the image, and builds static-data
     * observations for each requested object.
     */
    private fun extractFacts(
        request: ExtractionRequestSet,
        input: StaticDataInput.AndroidBootWithFacts,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity,
        scratchFaults: ScratchImageFaults,
        borrowedView: MaterialView?,
        operationCheckpoint: OperationCheckpoint? = null,
        preparedHandleMode: Boolean = false,
        typedRequest: AnalysisRequest? = null,
    ): ExtractionOutcome<ProviderReport> {
        val checkpoint = operationCheckpoint ?: OperationCheckpoint()
        return try {
            checkpoint.check()
            RequestValidator.validate(request, limits)?.let {
                return reject(RejectionStage.REQUEST_VALIDATION, it.value())
            }
            val expected = RequestValidator.expected(request, ProviderKind.STATIC_DATA)
            val report = input.dependencies()
            val declared = report.request()
            val built = producer()
            if (expected.isEmpty() ||
                report.attempts().any { it.kind() == ProviderKind.STATIC_DATA } ||
                report.producer() != built)
                return reject(RejectionStage.REQUEST_VALIDATION, "static.dependency_invalid")
            val ready = LinkedHashMap<Any, FactDependency>()
            val unavailable = LinkedHashMap<Any, StableCode>()
            for (item in expected) {
                val probe = item.probe as ProbeSpec.InitializedObject
                val handle: Any = if (preparedHandleMode) item.key else probe
                val matchingObjects =
                    request
                        .facts()
                        .singleOrNull { it.key() == item.key }
                        ?.probes()
                        ?.filterIsInstance<ProbeSpec.InitializedObject>()
                        ?.filter {
                            it.symbolName() == probe.symbolName() &&
                                it.typeName() == probe.typeName()
                        }
                        .orEmpty()
                if (matchingObjects.size != 1)
                    return reject(RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val requestedOwner =
                    request.facts().singleOrNull { it.key() == item.key }
                        ?: return reject(
                            RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val typedIndex =
                    if (preparedHandleMode)
                        item.key.removePrefix("kse.internal.query.").toIntOrNull()
                    else null
                val typedOwner =
                    typedIndex?.let { typedRequest?.queries()?.getOrNull(it) }
                        as? FactQuery.InitializedObject
                val exactTypedOwner =
                    if (preparedHandleMode) {
                        val ownerQuery =
                            typedOwner
                                ?: return reject(
                                    RejectionStage.REQUEST_VALIDATION,
                                    "object.dependencies_required")
                        if (ownerQuery.scope() != FactScope.kernelImage() ||
                            ownerQuery.symbolName() != probe.symbolName() ||
                            ownerQuery.typeName() != probe.typeName() ||
                            ownerQuery.verification() != requestedOwner.verification())
                            return reject(
                                RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                        ownerQuery
                    } else null
                val owner =
                    (if (exactTypedOwner != null)
                        declared
                            .queries()
                            .filterIsInstance<FactQuery.InitializedObject>()
                            .singleOrNull { query -> query == exactTypedOwner }
                    else
                        declared
                            .queries()
                            .filterIsInstance<FactQuery.InitializedObject>()
                            .singleOrNull { query ->
                                query.symbolName() == probe.symbolName() &&
                                    query.typeName() == probe.typeName() &&
                                    query.verification() == requestedOwner.verification()
                            })
                        ?: return reject(
                            RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                if (owner.symbolName() != probe.symbolName() ||
                    owner.typeName() != probe.typeName())
                    return reject(RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val layoutProbe =
                    FactQuery.structLayout(owner.scope(), owner.typeName(), owner.verification())
                val symbolProbe =
                    FactQuery.symbol(
                        owner.scope(),
                        owner.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        owner.verification())
                val layoutQuery =
                    if (preparedHandleMode)
                        declared.queries().filterIsInstance<FactQuery.StructLayout>().singleOrNull {
                            it == layoutProbe
                        }
                            ?: return reject(
                                RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                    else layoutProbe
                val symbolQuery =
                    if (preparedHandleMode)
                        declared.queries().filterIsInstance<FactQuery.SymbolLookup>().singleOrNull {
                            it == symbolProbe
                        }
                            ?: return reject(
                                RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                    else symbolProbe
                if (!declared.queries().contains(layoutQuery) ||
                    !declared.queries().contains(symbolQuery))
                    return reject(RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val layoutResult = report.result(layoutQuery)
                val symbolResult = report.result(symbolQuery)
                if (!layoutResult.usable() || !symbolResult.usable()) {
                    val missing = if (!layoutResult.usable()) "layout" else "symbol"
                    val state =
                        if (!layoutResult.usable()) layoutResult.state() else symbolResult.state()
                    unavailable[handle] =
                        StableCode("static.dependency_${missing}_${state.name.lowercase()}")
                    continue
                }
                val layoutCandidate = layoutResult.candidates().single()
                val symbolCandidate = symbolResult.candidates().single()
                val layout = layoutCandidate.value().layout()
                val address = symbolCandidate.value().value().toBits()
                val supports = ArrayList<SupportObservation>()
                for ((query, candidate) in
                    listOf(layoutQuery to layoutCandidate, symbolQuery to symbolCandidate)) {
                    val link = DependencyLink(query, candidate)
                    for (evidence in candidate.evidence()) supports +=
                        SupportObservation(
                            query,
                            candidate.value(),
                            evidence.method(),
                            evidence.location(),
                            evidence.source(),
                            evidence.supports(),
                            java.util.Optional.of(link))
                }
                ready[handle] = FactDependency(layout, address, supports)
            }
            var size: Long? = null
            var format = DetectedFormat.UNKNOWN
            var steps: List<ArtifactConversionStep> = emptyList()
            /**
             * Decodes an image into initialized-object values or returns the image's preparation
             * state.
             */
            fun decodeImage(image: PreparedImageAccess): Any =
                when (image) {
                    is PreparedImageAccess.Invalid -> {
                        format = image.format
                        steps = image.steps
                        image.state
                    }

                    is PreparedImageAccess.Ready -> {
                        format = image.format
                        steps = image.steps
                        if (preparedHandleMode && image.declaredSize == 0L)
                            return@decodeImage SourceState.FORMAT_UNSUPPORTED
                        if (!preparedHandleMode && image.endianness != Endianness.LITTLE)
                            return@decodeImage SourceState.TARGET_MISMATCH
                        if (!preparedHandleMode && image.declaredSize <= 0L)
                            return@decodeImage SourceState.FORMAT_UNSUPPORTED
                        if (preparedHandleMode && image.endianness != Endianness.LITTLE)
                            return@decodeImage SourceState.TARGET_MISMATCH
                        if (image.declaredSize < 0L)
                            return@decodeImage SourceState.FORMAT_UNSUPPORTED
                        val effective = minOf(image.declaredSize, image.size)
                        val values = LinkedHashMap<Any, FactValue.InitializedObjectValue>()
                        val locations = LinkedHashMap<Any, EvidenceLocation.InitializedObject>()
                        for ((handle, dependency) in ready) {
                            checkpoint.check()
                            val item =
                                expected.first { candidate ->
                                    (if (preparedHandleMode) candidate.key else candidate.probe) ==
                                        handle
                                }
                            val probe = item.probe as ProbeSpec.InitializedObject
                            val mapping = input.textImageOffset().toBits()
                            val start = mapping + dependency.address
                            val end = start + dependency.layout.byteSize().toBits()
                            if (java.lang.Long.compareUnsigned(start, mapping) < 0 ||
                                java.lang.Long.compareUnsigned(end, start) < 0 ||
                                java.lang.Long.compareUnsigned(end, effective) > 0) {
                                unavailable[handle] = StableCode("static.object_out_of_range")
                                continue
                            }
                            val value =
                                decodeStruct(
                                    dependency.layout, image.reader, start, end, checkpoint)
                            values[handle] =
                                FactValue.InitializedObjectValue(
                                    probe.symbolName(),
                                    probe.typeName(),
                                    UInt64.fromBits(dependency.address),
                                    value)
                            locations[handle] =
                                EvidenceLocation.InitializedObject(
                                    probe.symbolName(),
                                    probe.typeName(),
                                    UInt64.fromBits(dependency.address),
                                    input.textImageOffset(),
                                    UInt64.fromBits(start),
                                    UInt64.fromBits(effective),
                                    dependency.layout.byteSize())
                        }
                        FactReady(image, effective, values, locations)
                    }
                }

            val data: Any =
                try {
                    if (ready.isEmpty()) SourceState.NOT_OPENED
                    else if (borrowedView != null) {
                        size = borrowedView.sourceSize
                        format = borrowedView.rootFormat
                        steps = borrowedView.steps
                        when {
                            borrowedView.terminal != SourceState.READY -> borrowedView.terminal
                            borrowedView.reader == null ->
                                throw InputFailed(StableCode("input.borrowed_view_invalid"))
                            else ->
                                decodeImage(
                                    PreparedImageAccess.Ready(
                                        borrowedView.reader,
                                        borrowedView.reader.size,
                                        borrowedView.declaredImageSize ?: borrowedView.reader.size,
                                        borrowedView.endianness ?: Endianness.LITTLE,
                                        borrowedView.rootFormat,
                                        borrowedView.steps))
                        }
                    } else {
                        SourceReader.use(input.source(), checkpoint, classifyAccessDenial = true) {
                            source ->
                            size = source.size
                            if (source.size == 0L) return@use SourceState.EMPTY
                            KernelImageAccess.useStreaming(
                                source,
                                SourceKind.ANDROID_BOOT,
                                checkpoint,
                                scratchFaults,
                                classifyScratchFailures = true,
                                ::decodeImage)
                        }
                    }
                } catch (fault: PreparedResourcesAccess.ReadFault) {
                    mapPreparedReadFault(fault, checkpoint)
                } catch (failure: java.io.UncheckedIOException) {
                    val fault = failure.cause as? PreparedResourcesAccess.ReadFault ?: throw failure
                    mapPreparedReadFault(fault, checkpoint)
                } catch (_: OptionalOpenFailed) {
                    SourceState.READ_FAILED
                } catch (_: OptionalReadFailed) {
                    checkpoint.check()
                    SourceState.READ_FAILED
                } catch (_: OptionalAccessDenied) {
                    checkpoint.check()
                    SourceState.DENIED
                } catch (failure: InputFailed) {
                    checkpoint.check()
                    if (failure.detail.value() == "input.source_contract") throw failure
                    if (!preparedHandleMode) unavailable.clear()
                    SourceState.READ_FAILED
                }
            if (data is ExtractionOutcome<*>) {
                @Suppress("UNCHECKED_CAST")
                return data as ExtractionOutcome<ProviderReport>
            }
            val state = if (data is FactReady) SourceState.READY else data as SourceState
            val hard =
                state in
                    setOf(
                        SourceState.SOURCE_CORRUPT,
                        SourceState.TARGET_MISMATCH,
                        SourceState.LIMIT_EXCEEDED)
            val reason =
                StableCode(
                    if (state == SourceState.READY) "provider.completed"
                    else "static.${state.name.lowercase()}")
            val observations =
                expected.map { item ->
                    val probe = item.probe as ProbeSpec.InitializedObject
                    val handle: Any = if (preparedHandleMode) item.key else probe
                    when {
                        hard -> ProviderObservation.Failed(item.key, probe, reason)
                        data !is FactReady ->
                            ProviderObservation.Unavailable(
                                item.key, probe, unavailable[handle] ?: reason)

                        handle in unavailable ->
                            ProviderObservation.Unavailable(
                                item.key, probe, unavailable.getValue(handle))

                        else ->
                            ProviderObservation.Candidate(
                                item.key,
                                probe,
                                data.values.getValue(handle),
                                data.locations.getValue(handle),
                                ready.getValue(handle).supports)
                    }
                }
            val sourceKind =
                if (preparedHandleMode) borrowedView?.sourceKind ?: SourceKind.ANDROID_BOOT
                else SourceKind.ANDROID_BOOT
            val source =
                SourceReport(
                    sourceKind,
                    format,
                    state,
                    size?.let(UInt64::fromBits),
                    reason,
                    steps,
                    observations)
            val terminal =
                if (hard) ProviderTerminalState.FAILED
                else if (state == SourceState.READY) ProviderTerminalState.COMPLETED
                else ProviderTerminalState.NOT_APPLICABLE
            val provider =
                ProviderReport(
                    ProviderKind.STATIC_DATA, terminal, reason, built, emptyList(), listOf(source))
            if (!preparedHandleMode && !MergeValidationBridge.validateProvider(request, provider))
                reject(RejectionStage.REQUEST_VALIDATION, "provider.contract_violation")
            else ExtractionOutcome.Completed(provider)
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
        } catch (_: InputCleanupFailed) {
            fail(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: ScratchResourceFailed) {
            fail(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (_: InputFailed) {
            fail(FailureStage.COORDINATION, "input.source_contract")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
            }
            fail(FailureStage.INTERNAL_INVARIANT, "static.exception")
        }
    }

    /**
     * Tracks progress through iterative struct decoding, including the current member index and
     * output values.
     */
    private data class DecodeFrame(
        val layout: LayoutType.StructType,
        val base: Long,
        val limit: Long,
        val members: ArrayList<MemberResult>,
        var index: Int = 0
    )

    /** Maps a prepared-resource read fault to the source state used by static-data extraction. */
    private fun mapPreparedReadFault(
        fault: PreparedResourcesAccess.ReadFault,
        checkpoint: OperationCheckpoint
    ): SourceState =
        when (fault.kind()) {
            PreparedResourcesAccess.ReadFaultKind.READ -> {
                checkpoint.check()
                SourceState.READ_FAILED
            }

            PreparedResourcesAccess.ReadFaultKind.DENIED -> {
                checkpoint.check()
                SourceState.DENIED
            }

            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT ->
                throw InputFailed(StableCode("input.source_contract"))

            PreparedResourcesAccess.ReadFaultKind.RESOURCE -> throw ScratchResourceFailed()
            PreparedResourcesAccess.ReadFaultKind.CANCELLED -> {
                checkpoint.check()
                throw OperationStop(CancellationReason.CALLER_REQUEST)
            }
        }

    /**
     * Decodes a struct within the supplied image bounds, recursively constructing member values.
     */
    private fun decodeStruct(
        layout: LayoutType.StructType,
        reader: BoundedReader,
        base: Long,
        limit: Long,
        checkpoint: OperationCheckpoint
    ): InitializedValue.StructValue {
        val stack = ArrayDeque<DecodeFrame>()
        stack.addLast(frame(layout, base, limit))
        var completed: InitializedValue.StructValue? = null
        while (stack.isNotEmpty()) {
            checkpoint.check()
            val current = stack.last()
            if (current.index >= current.layout.members().size) {
                val value =
                    InitializedValue.StructValue(
                        current.layout.name(), current.layout.byteSize(), current.members)
                stack.removeLast()
                if (stack.isEmpty()) completed = value
                else {
                    val parent = stack.last()
                    val member = parent.layout.members()[parent.index - 1]
                    parent.members += MemberResult(member, MemberResult.Value(value))
                }
                continue
            }
            val member = current.layout.members()[current.index++]
            checkpoint.check()
            val offset = member.byteOffset().toBits()
            val at = current.base + offset
            val read =
                if (java.lang.Long.compareUnsigned(at, current.base) < 0 ||
                    java.lang.Long.compareUnsigned(at, current.limit) > 0)
                    MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                else
                    when (val type = member.type()) {
                        is LayoutType.UnsupportedType ->
                            if (type.reason() == "btf.type_cycle" ||
                                type.reason() == "btf.duplicate_member")
                                MemberResult.Invalid(StableCode(type.reason()))
                            else MemberResult.Unsupported(StableCode(type.reason()))

                        is LayoutType.StructType -> {
                            val childEnd = at + type.byteSize().toBits()
                            if (java.lang.Long.compareUnsigned(childEnd, at) < 0)
                                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                            else {
                                stack.addLast(frame(type, at, minOf(current.limit, childEnd)))
                                continue
                            }
                        }

                        is LayoutType.IntegerType -> {
                            val count = type.widthBits() / 8
                            if (count !in listOf(1, 2, 4, 8))
                                MemberResult.Unsupported(StableCode("static.width_unsupported"))
                            else if (java.lang.Long.compareUnsigned(at, current.limit) > 0 ||
                                count.toLong() > current.limit - at)
                                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                            else
                                MemberResult.Value(
                                    InitializedValue.IntegerValue(
                                        UInt64.fromBits(word(reader, at, count)),
                                        type.widthBits(),
                                        type.signed()))
                        }

                        is LayoutType.PointerType ->
                            if (java.lang.Long.compareUnsigned(at, current.limit) > 0 ||
                                8L > current.limit - at)
                                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                            else
                                MemberResult.Value(
                                    InitializedValue.PointerValue(
                                        UInt64.fromBits(word(reader, at, 8)),
                                        AddressSpace.STATIC_VIRTUAL))

                        is LayoutType.ArrayType -> {
                            val width =
                                when (val element = type.elementType()) {
                                    is LayoutType.IntegerType -> element.widthBits() / 8
                                    is LayoutType.PointerType -> 8
                                    else -> 0
                                }
                            val byteCount = width.toLong() * type.count().toLong()
                            if (width == 0)
                                MemberResult.Unsupported(StableCode("static.array_unsupported"))
                            else if (java.lang.Long.compareUnsigned(at, current.limit) > 0 ||
                                byteCount > current.limit - at)
                                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                            else {
                                val elements = ArrayList<InitializedValue>()
                                for (index in 0 until type.count()) {
                                    checkpoint.check()
                                    val elementAt = at + index.toLong() * width.toLong()
                                    val element =
                                        when (val item = type.elementType()) {
                                            is LayoutType.IntegerType ->
                                                InitializedValue.IntegerValue(
                                                    UInt64.fromBits(word(reader, elementAt, width)),
                                                    item.widthBits(),
                                                    item.signed())

                                            is LayoutType.PointerType ->
                                                InitializedValue.PointerValue(
                                                    UInt64.fromBits(word(reader, elementAt, width)),
                                                    AddressSpace.STATIC_VIRTUAL)

                                            else ->
                                                throw IllegalStateException(
                                                    "validated array element changed")
                                        }
                                    elements += element
                                }
                                MemberResult.Value(
                                    InitializedValue.ArrayValue(type.elementType(), elements))
                            }
                        }
                    }
            current.members += MemberResult(member, read)
        }
        return completed ?: throw IllegalStateException("object decoding produced no value")
    }

    /** Creates a decoding frame with capacity for the struct's declared members. */
    private fun frame(layout: LayoutType.StructType, base: Long, limit: Long) =
        DecodeFrame(layout, base, limit, ArrayList(layout.members().size))

    /** Reads a bounded word from the image as an unsigned value. */
    private fun word(reader: BoundedReader, at: Long, count: Int): Long {
        val bytes = reader.readFully(at, count).asReadOnlyBuffer()
        var result = 0L
        for (i in 0 until count) result = result or ((bytes.get(i).toLong() and 255L) shl (8 * i))
        return result
    }

    /** Returns a rejected extraction outcome for invalid request data. */
    private fun reject(stage: RejectionStage, detail: String) =
        ExtractionOutcome.Rejected<ProviderReport>(
            stage, ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /** Returns a failed extraction outcome for an internal or resource failure. */
    private fun fail(stage: FailureStage, detail: String) =
        ExtractionOutcome.Failed<ProviderReport>(
            stage, ExtractionFailure(StableCode("static.failed"), StableCode(detail)))
}
