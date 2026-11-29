package io.github.nickji2019.kernelsymbolextractor.internal.staticdata

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolImage
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** Consumes already verified BTF and Symbol reports, then reads one Image source. */
internal object StaticDataExtractionCoordinator {
    fun extract(request: ExtractionRequestSet?, input: StaticDataInput?, limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<StaticDataReport> {
        if (request == null || input == null)
            return reject(RejectionStage.REQUEST_VALIDATION, "object.null")
        if (input !is StaticDataInput.AndroidBootWithFacts)
            return reject(RejectionStage.REQUEST_VALIDATION, "static.dependencies_required")
        return extractFacts(request, input, limits, producer)
    }

    private data class FactDependency(val layout: LayoutType.StructType, val address: Long,
        val supports: List<SupportObservation>)
    private data class FactReady(val image: PreparedSymbolImage.Ready, val effective: Long,
        val values: Map<ProbeSpec.InitializedObject, FactValue.InitializedObjectValue>,
        val locations: Map<ProbeSpec.InitializedObject, EvidenceLocation.InitializedObject>)

    private fun extractFacts(request: ExtractionRequestSet, input: StaticDataInput.AndroidBootWithFacts,
        limits: ExtractionLimits, producer: () -> ExtractorBuildIdentity,
    ): ExtractionOutcome<StaticDataReport> {
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            RequestValidator.validate(request, limits)?.let {
                return reject(RejectionStage.REQUEST_VALIDATION, it.value())
            }
            val expected = RequestValidator.expected(request, ProviderKind.STATIC_DATA)
            val report = input.dependencies()
            val declared = report.request()
            val built = producer()
            if (expected.isEmpty() || request != AnalysisRequestAdapter.toLegacy(declared)
                || report.attempts().any { it.kind() == ProviderKind.STATIC_DATA }
                || report.producer() != built)
                return reject(RejectionStage.REQUEST_VALIDATION, "static.dependency_invalid")
            val ready = LinkedHashMap<ProbeSpec.InitializedObject, FactDependency>()
            val unavailable = LinkedHashMap<ProbeSpec.InitializedObject, StableCode>()
            for (item in expected) {
                val probe = item.probe as ProbeSpec.InitializedObject
                val objectQuery = declared.queries().filterIsInstance<FactQuery.InitializedObject>()
                    .singleOrNull { it.key() == item.key && it.symbolName() == probe.symbolName()
                        && it.typeName() == probe.typeName() }
                    ?: return reject(RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val layouts = declared.queries().filterIsInstance<FactQuery.StructLayout>()
                    .filter { it.key() == objectQuery.key() + ".layout"
                        && it.typeName() == probe.typeName()
                        && it.verification() == objectQuery.verification() }
                val symbols = declared.queries().filterIsInstance<FactQuery.SymbolLookup>()
                    .filter { it.key() == objectQuery.key() + ".symbol"
                        && it.symbolName() == probe.symbolName()
                        && it.addressSpace() == AddressSpace.TEXT_RELATIVE
                        && it.filter() == SymbolFilter.any()
                        && it.verification() == objectQuery.verification() }
                if (layouts.size != 1 || symbols.size != 1)
                    return reject(RejectionStage.REQUEST_VALIDATION, "object.dependencies_required")
                val layoutQuery = layouts.single()
                val symbolQuery = symbols.single()
                val layoutResult = report.result(layoutQuery)
                val symbolResult = report.result(symbolQuery)
                if (!layoutResult.usable() || !symbolResult.usable()) {
                    val missing = if (!layoutResult.usable()) "layout" else "symbol"
                    val state = if (!layoutResult.usable()) layoutResult.state() else symbolResult.state()
                    unavailable[probe] = StableCode("static.dependency_${missing}_${state.name.lowercase()}")
                    continue
                }
                val layoutCandidate = layoutResult.candidates().single()
                val symbolCandidate = symbolResult.candidates().single()
                val layout = layoutCandidate.value().layout()
                val address = symbolCandidate.value().value().toBits()
                val supports = ArrayList<SupportObservation>()
                for ((query, candidate) in listOf(layoutQuery to layoutCandidate,
                    symbolQuery to symbolCandidate)) {
                    val link = DependencyLink(query, candidate)
                    for (evidence in candidate.evidence()) supports += SupportObservation(
                        evidence.probe(), candidate.value(), evidence.location(),
                        ProviderProbeCatalog.family(evidence.providerKind()), evidence.supports(),
                        java.util.Optional.of(link))
                }
                ready[probe] = FactDependency(layout, address, supports)
            }
            var size: Long? = null
            var format = DetectedFormat.UNKNOWN
            var steps: List<ArtifactConversionStep> = emptyList()
            val data: Any = if (ready.isEmpty()) SourceState.NOT_OPENED else try {
                SourceReader.use(input.source(), checkpoint, classifyAccessDenial = true) { source ->
                    size = source.size
                    if (source.size == 0L) return@use SourceState.EMPTY
                    if (source.size > limits.maxArtifactBytes().toBits()) return@use SourceState.LIMIT_EXCEEDED
                    when (val image = ArtifactResolver.prepareSymbolImage(source,
                        SourceKind.ANDROID_BOOT, checkpoint)) {
                        is PreparedSymbolImage.Invalid -> {
                            format = image.format; steps = image.steps; image.state
                        }
                        is PreparedSymbolImage.Ready -> {
                            format = image.format; steps = image.steps
                            if (image.endianness != Endianness.LITTLE) return@use SourceState.TARGET_MISMATCH
                            if (image.declaredSize <= 0L) return@use SourceState.FORMAT_UNSUPPORTED
                            val effective = minOf(image.declaredSize, image.size.toLong())
                            val values = LinkedHashMap<ProbeSpec.InitializedObject,
                                FactValue.InitializedObjectValue>()
                            val locations = LinkedHashMap<ProbeSpec.InitializedObject,
                                EvidenceLocation.InitializedObject>()
                            for ((probe, dependency) in ready) {
                                checkpoint.check()
                                val mapping = input.textImageOffset().toBits()
                                val start = mapping + dependency.address
                                val end = start + dependency.layout.byteSize().toBits()
                                if (java.lang.Long.compareUnsigned(start, mapping) < 0 ||
                                    java.lang.Long.compareUnsigned(end, start) < 0 ||
                                    java.lang.Long.compareUnsigned(end, effective) > 0 ||
                                    dependency.layout.byteSize().toBits() > 1_048_576L) {
                                    unavailable[probe] = StableCode("static.object_out_of_range")
                                    continue
                                }
                                val value = decodeStruct(dependency.layout, image.bytes,
                                    start.toInt(), end.toInt(), 0)
                                values[probe] = FactValue.InitializedObjectValue(probe.symbolName(),
                                    probe.typeName(), UInt64.fromBits(dependency.address), value)
                                locations[probe] = EvidenceLocation.InitializedObject(probe.symbolName(),
                                    probe.typeName(), UInt64.fromBits(dependency.address),
                                    input.textImageOffset(), UInt64.fromBits(start),
                                    UInt64.fromBits(effective), dependency.layout.byteSize())
                            }
                            FactReady(image, effective, values, locations)
                        }
                    }
                }
            } catch (_: OptionalOpenFailed) { SourceState.READ_FAILED }
              catch (_: OptionalReadFailed) { checkpoint.check(); SourceState.READ_FAILED }
              catch (_: OptionalAccessDenied) { checkpoint.check(); SourceState.DENIED }
            if (data is ExtractionOutcome<*>) {
                @Suppress("UNCHECKED_CAST")
                return data as ExtractionOutcome<StaticDataReport>
            }
            val state = if (data is FactReady) SourceState.READY else data as SourceState
            val hard = state in setOf(SourceState.SOURCE_CORRUPT,
                SourceState.TARGET_MISMATCH, SourceState.LIMIT_EXCEEDED)
            val reason = StableCode(if (state == SourceState.READY) "provider.completed"
                else "static.${state.name.lowercase()}")
            val observations = expected.map { item ->
                val probe = item.probe as ProbeSpec.InitializedObject
                when {
                    hard -> ProviderObservation.Failed(item.key, probe, reason)
                    data !is FactReady -> ProviderObservation.Unavailable(item.key, probe,
                        unavailable[probe] ?: reason)
                    probe in unavailable -> ProviderObservation.Unavailable(item.key, probe,
                        unavailable.getValue(probe))
                    else -> ProviderObservation.Candidate(item.key, probe,
                        data.values.getValue(probe), data.locations.getValue(probe),
                        ready.getValue(probe).supports)
                }
            }
            val source = SourceReport(SourceKind.ANDROID_BOOT, format, state,
                size?.let(UInt64::fromBits), reason, steps, observations)
            val terminal = if (hard) ProviderTerminalState.FAILED
                else if (state == SourceState.READY) ProviderTerminalState.COMPLETED
                else ProviderTerminalState.NOT_APPLICABLE
            val provider = ProviderReport(ProviderKind.STATIC_DATA, terminal, reason,
                built, emptyList(), listOf(source))
            ReportMerger.finish(request, StaticDataReport(request, built, provider), limits) { built }
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<StaticDataReport>(stopped.reason)
        } catch (_: InputCleanupFailed) {
            fail(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: InputFailed) {
            fail(FailureStage.COORDINATION, "input.source_contract")
        } catch (_: Exception) {
            try { checkpoint.check() } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<StaticDataReport>(stopped.reason)
            }
            fail(FailureStage.INTERNAL_INVARIANT, "static.exception")
        }
    }

    private fun decodeStruct(layout: LayoutType.StructType, bytes: ByteArray,
        base: Int, limit: Int, depth: Int): InitializedValue.StructValue {
        val structEnd = minOf(limit.toLong(), base.toLong() + layout.byteSize().toBits()).toInt()
        val members = layout.members().map { member ->
            val at = base.toLong() + member.byteOffset().toBits()
            val read = if (at < 0 || at > structEnd)
                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                else decode(member.type(), bytes, at.toInt(), structEnd, depth + 1)
            MemberResult(member, read)
        }
        return InitializedValue.StructValue(layout.name(), layout.byteSize(), members)
    }

    private fun decode(type: LayoutType, bytes: ByteArray, at: Int,
        limit: Int, depth: Int): MemberResult.ReadResult {
        if (depth > 4) return MemberResult.Unsupported(StableCode("static.depth_limit"))
        return when (type) {
            is LayoutType.UnsupportedType -> if (type.reason() == "btf.type_cycle" ||
                type.reason() == "btf.duplicate_member") MemberResult.Invalid(StableCode(type.reason()))
                else MemberResult.Unsupported(StableCode(type.reason()))
            is LayoutType.StructType -> MemberResult.Value(decodeStruct(type, bytes, at, limit, depth))
            is LayoutType.IntegerType -> {
                val count = type.widthBits() / 8
                if (count !in listOf(1, 2, 4, 8)) MemberResult.Unsupported(StableCode("static.width_unsupported"))
                else if (at > limit - count) MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                else MemberResult.Value(InitializedValue.IntegerValue(UInt64.fromBits(word(bytes, at, count)),
                    type.widthBits(), type.signed()))
            }
            is LayoutType.PointerType -> if (at > limit - 8)
                MemberResult.Unavailable(StableCode("static.member_out_of_range"))
            else MemberResult.Value(InitializedValue.PointerValue(UInt64.fromBits(word(bytes, at, 8)),
                AddressSpace.STATIC_VIRTUAL))
            is LayoutType.ArrayType -> {
                val width = when (val element = type.elementType()) {
                    is LayoutType.IntegerType -> element.widthBits() / 8
                    is LayoutType.PointerType -> 8
                    else -> 0
                }
                if (width == 0 || type.count() !in 0..64) MemberResult.Unsupported(StableCode("static.array_unsupported"))
                else if (at.toLong() + width.toLong() * type.count() > limit)
                    MemberResult.Unavailable(StableCode("static.member_out_of_range"))
                else {
                    val elements = ArrayList<InitializedValue>(type.count())
                    for (i in 0 until type.count()) {
                        when (val read = decode(type.elementType(), bytes, at + i * width,
                            limit, depth + 1)) {
                            is MemberResult.Value -> elements += read.value()
                            else -> return read
                        }
                    }
                    MemberResult.Value(InitializedValue.ArrayValue(type.elementType(), elements))
                }
            }
        }
    }

    private fun word(bytes: ByteArray, at: Int, count: Int): Long {
        var result = 0L
        for (i in 0 until count) result = result or ((bytes[at + i].toLong() and 255L) shl (8 * i))
        return result
    }
    private fun reject(stage: RejectionStage, detail: String) = ExtractionOutcome.Rejected<StaticDataReport>(
        stage, ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))
    private fun fail(stage: FailureStage, detail: String) = ExtractionOutcome.Failed<StaticDataReport>(
        stage, ExtractionFailure(StableCode("static.failed"), StableCode(detail)))
}
