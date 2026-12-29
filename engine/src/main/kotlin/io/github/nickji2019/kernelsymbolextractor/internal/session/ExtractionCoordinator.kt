/*
 * Coordinates BTF conversion and extraction from submitted materials or prepared resources.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.MergeValidationBridge
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.ResolvedBtfOccurrence
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.BtfEvidenceProvider
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.UnrepresentableBtfCount
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler

/**
 * Provides BTF conversion and extraction entry points that validate requests, enforce limits, and
 * preserve cancellation and failure stages.
 */
internal object ExtractionCoordinator {
    /**
     * Converts an artifact source to BTF material after checking the input, target, and
     * artifact-size limit.
     */
    fun convert(
        source: KernelSource?,
        kind: SourceKind,
        target: BtfTarget?,
        limits: ExtractionLimits
    ): BtfConversionOutcome {
        if (source == null || target == null) return conversionRejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            val material =
                try {
                    SourceReader.use(source, checkpoint, cleanupFailureDominates = true) { reader ->
                        when {
                            reader.size == 0L ->
                                BtfMaterial(
                                    kind,
                                    DetectedFormat.UNKNOWN,
                                    target,
                                    SourceState.EMPTY,
                                    StableCode("input.empty"),
                                    UInt64.fromBits(0),
                                    emptyList(),
                                    null)

                            reader.size > limits.maxArtifactBytes().toBits() ->
                                BtfMaterial(
                                    kind,
                                    DetectedFormat.UNKNOWN,
                                    target,
                                    SourceState.LIMIT_EXCEEDED,
                                    StableCode("limit.exceeded"),
                                    UInt64.fromBits(reader.size),
                                    emptyList(),
                                    null)

                            else -> ArtifactResolver.convert(reader, kind, target, checkpoint)
                        }
                    }
                } catch (_: OptionalOpenFailed) {
                    BtfMaterial(
                        kind,
                        DetectedFormat.UNKNOWN,
                        target,
                        SourceState.READ_FAILED,
                        StableCode("input.open_failed"),
                        null,
                        emptyList(),
                        null)
                } catch (_: OptionalReadFailed) {
                    BtfMaterial(
                        kind,
                        DetectedFormat.UNKNOWN,
                        target,
                        SourceState.READ_FAILED,
                        StableCode("input.read_failed"),
                        null,
                        emptyList(),
                        null)
                }
            checkpoint.check()
            BtfConversionOutcome.Completed(material)
        } catch (stopped: OperationStop) {
            BtfConversionOutcome.Cancelled(stopped.reason)
        } catch (_: InputCleanupFailed) {
            conversionFailed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: ScratchResourceFailed) {
            conversionFailed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (_: OutOfMemoryError) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return BtfConversionOutcome.Cancelled(stopped.reason)
            }
            conversionFailed(FailureStage.RESOURCE, "resource.allocation_failed")
        } catch (failure: InputFailed) {
            conversionFailed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return BtfConversionOutcome.Cancelled(stopped.reason)
            }
            conversionFailed(FailureStage.INTERNAL_INVARIANT, "conversion.exception")
        }
    }

    /**
     * Analyzer-only borrowed conversion. The caller owns the SourceReader and any prepared Image
     * view.
     */
    fun convert(
        source: SourceReader,
        kind: SourceKind,
        target: BtfTarget,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint,
        preparedImage: MaterialView? = null
    ): BtfConversionOutcome {
        return try {
            checkpoint.check()
            val material =
                when {
                    source.size == 0L ->
                        BtfMaterial(
                            kind,
                            DetectedFormat.UNKNOWN,
                            target,
                            SourceState.EMPTY,
                            StableCode("input.empty"),
                            UInt64.fromBits(0),
                            emptyList(),
                            null)

                    source.size > limits.maxArtifactBytes().toBits() ->
                        BtfMaterial(
                            kind,
                            DetectedFormat.UNKNOWN,
                            target,
                            SourceState.LIMIT_EXCEEDED,
                            StableCode("limit.exceeded"),
                            UInt64.fromBits(source.size),
                            emptyList(),
                            null)

                    preparedImage != null ->
                        ArtifactResolver.convertPreparedImage(preparedImage, target, checkpoint)

                    else -> ArtifactResolver.convert(source, kind, target, checkpoint)
                }
            checkpoint.check()
            BtfConversionOutcome.Completed(material)
        } catch (stopped: OperationStop) {
            BtfConversionOutcome.Cancelled(stopped.reason)
        } catch (_: OptionalReadFailed) {
            checkpoint.check()
            BtfConversionOutcome.Completed(
                BtfMaterial(
                    kind,
                    DetectedFormat.UNKNOWN,
                    target,
                    SourceState.READ_FAILED,
                    StableCode("input.read_failed"),
                    UInt64.fromBits(source.size),
                    emptyList(),
                    null))
        } catch (_: InputCleanupFailed) {
            conversionFailed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: ScratchResourceFailed) {
            conversionFailed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (failure: InputFailed) {
            conversionFailed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: OutOfMemoryError) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return BtfConversionOutcome.Cancelled(stopped.reason)
            }
            conversionFailed(FailureStage.RESOURCE, "resource.allocation_failed")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return BtfConversionOutcome.Cancelled(stopped.reason)
            }
            conversionFailed(FailureStage.INTERNAL_INVARIANT, "conversion.exception")
        }
    }

    /**
     * Extracts BTF observations from submitted materials, validating each occurrence and aggregate
     * temporary-byte use.
     */
    fun extractBtf(
        request: ExtractionRequestSet?,
        submitted: List<BtfMaterial>?,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<ProviderReport> =
        extractBtfOccurrences(
            request,
            submitted?.map(::ResolvedBtfOccurrence),
            limits,
            producer,
            enforceOccurrenceCount = true)

    /**
     * Validates and collects observations from BTF occurrences, optionally enforcing the
     * root-artifact count limit.
     */
    private fun extractBtfOccurrences(
        request: ExtractionRequestSet?,
        submitted: List<ResolvedBtfOccurrence>?,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity,
        enforceOccurrenceCount: Boolean
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || submitted == null) return rejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            val occurrences =
                try {
                    java.util.List.copyOf(submitted)
                } catch (_: Exception) {
                    return rejected("object.invalid")
                }
            RequestValidator.validate(request, limits)?.let {
                return rejected(it.value())
            }
            val probes = RequestValidator.expected(request, ProviderKind.BTF)
            if (probes.isEmpty()) return rejected("provider.no_requested_probes")
            if (occurrences.isEmpty()) return rejected("input.empty")
            if (enforceOccurrenceCount && occurrences.size > limits.maxRootArtifacts())
                return rejected("object.limit")
            var total = 0L
            for (occurrence in occurrences) {
                checkpoint.check()
                val material = occurrence.material
                if (material.state() in
                    setOf(
                        SourceState.SYMBOL_ABSENT,
                        SourceState.SYMBOL_AMBIGUOUS,
                        SourceState.REDACTED,
                        SourceState.DENIED))
                    return rejected("provider.contract_violation")
                val size = material.data()?.remaining()?.toLong() ?: 0L
                if (size > limits.maxTemporaryBytes().toBits() - total)
                    return rejected("object.limit")
                total += size
            }
            val built = producer()
            val provider =
                BtfEvidenceProvider.collectOccurrences(
                    occurrences, probes, limits, checkpoint, built)
            checkpoint.check()
            if (!MergeValidationBridge.validateProvider(request, provider))
                rejected("provider.contract_violation")
            else ExtractionOutcome.Completed(provider)
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
        } catch (_: UnrepresentableBtfCount) {
            resourceFailure("resource.unrepresentable")
        } catch (_: EvidenceReconciler.LimitExceeded) {
            rejected("object.limit")
        } catch (_: OutOfMemoryError) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
            }
            resourceFailure("resource.allocation_failed")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<ProviderReport>(stopped.reason)
            }
            ExtractionOutcome.Failed<ProviderReport>(
                FailureStage.INTERNAL_INVARIANT,
                ExtractionFailure(
                    StableCode("internal.invariant"), StableCode("extract.exception")))
        }
    }

    /** Converts already-selected BTF/Image resources under one caller-held multi-owner borrow. */
    fun extractPreparedBtf(
        request: ExtractionRequestSet?,
        submitted: List<KernelResource>?,
        borrow: PreparedResourcesAccess.CallBorrow?,
        limits: ExtractionLimits,
        producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
        discovery: ArtifactResolver.PreparedImageDiscovery? = null
    ): ExtractionOutcome<ProviderReport> {
        if (request == null || submitted == null || borrow == null) return rejected("object.null")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            val resources =
                try {
                    java.util.List.copyOf(submitted)
                } catch (_: Exception) {
                    return rejected("object.invalid")
                }
            if (resources.isEmpty()) return rejected("input.empty")
            if (resources.size > limits.maxRootArtifacts()) return rejected("object.limit")
            val materials = ArrayList<ResolvedBtfOccurrence>(resources.size)
            for (resource in resources) {
                checkpoint.check()
                if (resource !is BtfTable && resource !is Arm64Image)
                    return rejected("btf.input_invalid")
                val reader = SourceReader.fromPrepared(borrow, resource, checkpoint)
                val rootSize = borrow.rootSourceSize(resource)
                try {
                    materials +=
                        ArtifactResolver.convertPreparedOccurrences(
                            resource, reader, rootSize, checkpoint, discovery)
                } catch (_: OptionalReadFailed) {
                    materials +=
                        ResolvedBtfOccurrence(
                            preparedReadFailure(resource, rootSize, "input.read_failed"))
                } catch (_: OptionalAccessDenied) {
                    materials +=
                        ResolvedBtfOccurrence(
                            preparedReadFailure(resource, rootSize, "input.read_failed"))
                }
            }
            checkpoint.check()
            extractBtfOccurrences(
                request, materials, limits, producer, enforceOccurrenceCount = false)
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled(stopped.reason)
        } catch (_: InputCleanupFailed) {
            ExtractionOutcome.Failed(
                FailureStage.CLEANUP,
                ExtractionFailure(
                    StableCode("resource.failed"), StableCode("resource.cleanup_failed")))
        } catch (_: ScratchResourceFailed) {
            resourceFailure("resource.scratch_failed")
        } catch (failure: InputFailed) {
            ExtractionOutcome.Failed(
                FailureStage.COORDINATION,
                ExtractionFailure(StableCode("input.failed"), failure.detail))
        } catch (_: OutOfMemoryError) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled(stopped.reason)
            }
            resourceFailure("resource.allocation_failed")
        } catch (_: Exception) {
            try {
                checkpoint.check()
            } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled(stopped.reason)
            }
            ExtractionOutcome.Failed(
                FailureStage.INTERNAL_INVARIANT,
                ExtractionFailure(
                    StableCode("internal.invariant"), StableCode("extract.exception")))
        }
    }

    /**
     * Creates a BTF material with the prepared resource's origin metadata when reading it fails.
     */
    private fun preparedReadFailure(
        resource: KernelResource,
        rootSize: Long,
        reason: String
    ): BtfMaterial {
        val origin = resource.origin()
        val target =
            when (resource) {
                is BtfTable -> resource.target()
                is Arm64Image ->
                    if (resource.endianness() == Endianness.LITTLE) BtfTarget.AARCH64_LE
                    else BtfTarget.AARCH64_BE

                else -> BtfTarget.AARCH64_LE
            }
        return BtfMaterial(
            origin.sourceKind(),
            origin.format(),
            target,
            SourceState.READ_FAILED,
            StableCode(reason),
            UInt64.fromBits(rootSize),
            origin.steps(),
            null)
    }

    /** Builds a rejected conversion outcome for invalid input or target requests. */
    private fun conversionRejected(detail: String): BtfConversionOutcome.Rejected =
        BtfConversionOutcome.Rejected(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /**
     * Builds a failed conversion outcome, classifying cleanup and resource stages as resource
     * failures.
     */
    private fun conversionFailed(stage: FailureStage, detail: String): BtfConversionOutcome.Failed =
        BtfConversionOutcome.Failed(
            stage,
            ExtractionFailure(
                StableCode(
                    if (stage in setOf(FailureStage.CLEANUP, FailureStage.RESOURCE))
                        "resource.failed"
                    else "input.failed"),
                StableCode(detail)))

    /** Builds a rejected provider extraction outcome for the supplied request-validation reason. */
    private fun rejected(detail: String): ExtractionOutcome.Rejected<ProviderReport> =
        ExtractionOutcome.Rejected<ProviderReport>(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /** Builds a failed provider extraction outcome for a resource failure. */
    private fun resourceFailure(detail: String): ExtractionOutcome.Failed<ProviderReport> =
        ExtractionOutcome.Failed<ProviderReport>(
            FailureStage.RESOURCE,
            ExtractionFailure(StableCode("resource.failed"), StableCode(detail)))
}
