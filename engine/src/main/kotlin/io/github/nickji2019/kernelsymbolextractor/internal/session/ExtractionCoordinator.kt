package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfEvidenceProvider
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger

internal object ExtractionCoordinator {
    fun convert(source: ArtifactSource?, kind: SourceKind, target: BtfTarget?,
        limits: ExtractionLimits): BtfConversionOutcome {
        if (source == null || target == null) return conversionRejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            val material = try {
                SourceReader.use(source, checkpoint) { reader ->
                    when {
                        reader.size == 0L -> BtfMaterial(kind, DetectedFormat.UNKNOWN, target,
                            SourceState.EMPTY, StableCode("input.empty"), UInt64.fromBits(0),
                            emptyList(), null)
                        reader.size > limits.maxArtifactBytes().toBits() -> BtfMaterial(kind,
                            DetectedFormat.UNKNOWN, target, SourceState.LIMIT_EXCEEDED,
                            StableCode("limit.exceeded"), UInt64.fromBits(reader.size),
                            emptyList(), null)
                        else -> ArtifactResolver.convert(reader, kind, target, limits, checkpoint)
                    }
                }
            } catch (_: OptionalOpenFailed) {
                BtfMaterial(kind, DetectedFormat.UNKNOWN, target, SourceState.READ_FAILED,
                    StableCode("input.open_failed"), null, emptyList(), null)
            }
            checkpoint.check()
            BtfConversionOutcome.Completed(material)
        } catch (stopped: OperationStop) {
            BtfConversionOutcome.Cancelled(stopped.reason)
        } catch (_: InputCleanupFailed) {
            conversionFailed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (failure: InputFailed) {
            conversionFailed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: Exception) {
            try { checkpoint.check() } catch (stopped: OperationStop) {
                return BtfConversionOutcome.Cancelled(stopped.reason)
            }
            conversionFailed(FailureStage.INTERNAL_INVARIANT, "conversion.exception")
        }
    }

    fun extractBtf(request: ExtractionRequestSet?, submitted: List<BtfMaterial>?,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<BtfReport> {
        if (request == null || submitted == null) return rejected("object.null")
        val materials = try { java.util.List.copyOf(submitted) }
            catch (_: Exception) { return rejected("object.invalid") }
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            RequestValidator.validate(request, limits)?.let { return rejected(it.value()) }
            val probes = RequestValidator.expected(request, ProviderKind.BTF)
            if (probes.isEmpty()) return rejected("provider.no_requested_probes")
            if (materials.isEmpty()) return rejected("input.empty")
            if (materials.size > limits.maxRootArtifacts()) return rejected("object.limit")
            var total = 0L
            for (material in materials) {
                checkpoint.check()
                if (material.state() in setOf(SourceState.SYMBOL_ABSENT,
                    SourceState.SYMBOL_AMBIGUOUS, SourceState.REDACTED, SourceState.DENIED))
                    return rejected("provider.contract_violation")
                val size = material.data()?.size()?.toLong() ?: 0L
                if (size > limits.maxTemporaryBytes().toBits() - total)
                    return rejected("object.limit")
                total += size
            }
            val built = producer()
            val provider = BtfEvidenceProvider.collect(materials, probes, limits, checkpoint, built)
            checkpoint.check()
            ReportMerger.finish(request, BtfReport(request, built, provider), limits) { built }
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<BtfReport>(stopped.reason)
        } catch (_: EvidenceReconciler.LimitExceeded) {
            rejected("object.limit")
        } catch (_: Exception) {
            try { checkpoint.check() } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<BtfReport>(stopped.reason)
            }
            ExtractionOutcome.Failed<BtfReport>(FailureStage.INTERNAL_INVARIANT,
                ExtractionFailure(StableCode("internal.invariant"), StableCode("extract.exception")))
        }
    }

    private fun conversionRejected(detail: String): BtfConversionOutcome.Rejected =
        BtfConversionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    private fun conversionFailed(stage: FailureStage, detail: String): BtfConversionOutcome.Failed =
        BtfConversionOutcome.Failed(stage,
            ExtractionFailure(StableCode(if (stage == FailureStage.CLEANUP) "resource.failed"
                else "input.failed"), StableCode(detail)))

    private fun rejected(detail: String): ExtractionOutcome.Rejected<BtfReport> =
        ExtractionOutcome.Rejected<BtfReport>(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))
}
