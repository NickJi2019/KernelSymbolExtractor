package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

internal object SymbolExtractionCoordinator {
    fun extract(request: ExtractionRequestSet?, input: SymbolInput?, limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<SymbolReport> {
        if (request == null || input == null) return rejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            RequestValidator.validate(request, limits)?.let { return rejected(it.value()) }
            val probes = RequestValidator.expected(request, ProviderKind.SYMBOL)
            if (probes.isEmpty()) return rejected("provider.no_requested_probes")
            val kind = when (input) {
                is SymbolInput.SystemMap -> SourceKind.SYSTEM_MAP
                is SymbolInput.KallsymsText -> SourceKind.KALLSYMS_TEXT
                is SymbolInput.ProcKallsyms -> SourceKind.PROC_KALLSYMS
                is SymbolInput.AndroidBoot -> SourceKind.ANDROID_BOOT
                is SymbolInput.Arm64Image -> SourceKind.ARM64_IMAGE
                is SymbolInput.Vmlinux -> SourceKind.ELF_VMLINUX
            }
            val space = when (input) {
                is SymbolInput.ProcKallsyms -> AddressSpace.RUNTIME_VIRTUAL
                is SymbolInput.KallsymsText -> input.declaredSpace()
                else -> AddressSpace.STATIC_VIRTUAL
            }
            var knownSize: Long? = null
            var detected = DetectedFormat.UNKNOWN
            var steps: List<ArtifactConversionStep> = emptyList()
            val data = try {
                SourceReader.use(input.source(), checkpoint, classifyAccessDenial = true) { source ->
                    knownSize = source.size
                    if (source.size == 0L) return@use SymbolSourceData(SourceState.EMPTY,
                        "input.empty", DetectedFormat.UNKNOWN, 0, kind, space)
                    if (source.size > limits.maxArtifactBytes().toBits())
                        return@use SymbolSourceData(SourceState.LIMIT_EXCEEDED, "input.limit",
                            DetectedFormat.UNKNOWN, source.size, kind, space)
                    when (input) {
                        is SymbolInput.SystemMap, is SymbolInput.KallsymsText,
                            is SymbolInput.ProcKallsyms -> {
                            val anchor = textAnchorIfNeeded(probes, source, checkpoint) {
                                accept -> TextSymbolParser.walk(source, kind, space, checkpoint, accept)
                            }
                            val collector = SymbolQueryCollector(probes.map { it.probe }, space, anchor)
                            val parsed = TextSymbolParser.walk(source, kind, space, checkpoint,
                                collector::accept).copy(entries = collector.entries())
                            detected = parsed.format
                            parsed
                        }
                        is SymbolInput.Vmlinux -> {
                            val anchor = textAnchorIfNeeded(probes, source, checkpoint) {
                                accept -> ElfSymbolParser.walk(source, checkpoint, accept)
                            }
                            val collector = SymbolQueryCollector(probes.map { it.probe }, space, anchor)
                            val parsed = ElfSymbolParser.walk(source, checkpoint,
                                collector::accept).copy(entries = collector.entries())
                            detected = parsed.format
                            parsed
                        }
                        is SymbolInput.AndroidBoot, is SymbolInput.Arm64Image -> {
                            SymbolImageAccess.use(source, kind, checkpoint) { prepared ->
                                when (prepared) {
                                    is PreparedSymbolAccess.Invalid -> SymbolSourceData(prepared.state,
                                        prepared.reason, prepared.format, source.size, kind, space,
                                        steps = prepared.steps)
                                    is PreparedSymbolAccess.Ready -> {
                                        detected = prepared.format
                                        steps = prepared.steps
                                        val image = EmbeddedImage(prepared.reader,
                                            prepared.size, prepared.declaredSize, prepared.endianness,
                                            prepared.format, prepared.steps)
                                        val anchor = textAnchorIfNeeded(probes, source, checkpoint) {
                                            accept -> EmbeddedKallsymsParser.walk(image, kind,
                                                checkpoint, accept)
                                        }
                                        val collector = SymbolQueryCollector(probes.map { it.probe },
                                            space, anchor)
                                        EmbeddedKallsymsParser.walk(image, kind, checkpoint,
                                            collector::accept).copy(sourceSize = source.size,
                                                entries = collector.entries())
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: OptionalOpenFailed) {
                SymbolSourceData(SourceState.READ_FAILED, "input.open_failed", detected,
                    null, kind, space)
            } catch (_: OptionalReadFailed) {
                checkpoint.check()
                SymbolSourceData(SourceState.READ_FAILED, "input.read_failed", detected,
                    knownSize, kind, space, steps = steps)
            } catch (_: OptionalAccessDenied) {
                checkpoint.check()
                SymbolSourceData(SourceState.DENIED, "input.denied", detected,
                    knownSize, kind, space, steps = steps)
            } catch (problem: SymbolProblem) {
                SymbolSourceData(problem.state, problem.reason, detected,
                    knownSize, kind, space, steps = steps)
            }
            checkpoint.check()
            val built = producer()
            val provider = SymbolEvidenceProvider.collect(data, probes, limits, checkpoint, built)
            ReportMerger.finish(request, SymbolReport(request, built, provider), limits) { built }
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<SymbolReport>(stopped.reason)
        } catch (_: InputCleanupFailed) {
            failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (failure: InputFailed) {
            failed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: EvidenceReconciler.LimitExceeded) {
            rejected("object.limit")
        } catch (_: Exception) {
            try { checkpoint.check() } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<SymbolReport>(stopped.reason)
            }
            failed(FailureStage.INTERNAL_INVARIANT, "symbol.exception")
        }
    }

    private fun textAnchorIfNeeded(probes: List<RequestedProbe>, source: SourceReader,
        checkpoint: OperationCheckpoint,
        walk: ((SymbolEntry) -> Unit) -> SymbolSourceData): Long? {
        if (probes.none { it.probe is ProbeSpec.SymbolNeighbor &&
                (it.probe as ProbeSpec.SymbolNeighbor).space() == AddressSpace.TEXT_RELATIVE })
            return null
        val anchors = HashSet<Long>()
        walk { entry ->
            if (entry.name == "_text" && !entry.absolute && entry.address != 0L)
                anchors += entry.address
        }
        checkpoint.check()
        return anchors.singleOrNull()
    }

    private fun rejected(detail: String) = ExtractionOutcome.Rejected<SymbolReport>(RejectionStage.REQUEST_VALIDATION,
        ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    private fun failed(stage: FailureStage, detail: String) = ExtractionOutcome.Failed<SymbolReport>(stage,
        ExtractionFailure(StableCode("input.failed"), StableCode(detail)))
}
