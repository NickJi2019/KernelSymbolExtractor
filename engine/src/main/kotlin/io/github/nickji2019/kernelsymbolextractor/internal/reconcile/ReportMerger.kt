package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestValidator
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe

/** Validates public reports and recalculates facts without retaining state. */
internal object ReportMerger {
    fun <R : ProviderExtractionReport> finish(request: ExtractionRequestSet, report: R,
        limits: ExtractionLimits, producer: () -> ExtractorBuildIdentity): ExtractionOutcome<R> =
        when (val checked = merge(request, listOf(report), limits, producer)) {
            is ExtractionOutcome.Completed -> ExtractionOutcome.Completed(report)
            is ExtractionOutcome.Rejected -> ExtractionOutcome.Rejected<R>(checked.stage(), checked.failure())
            is ExtractionOutcome.Failed -> ExtractionOutcome.Failed<R>(checked.stage(), checked.failure())
            is ExtractionOutcome.Cancelled -> ExtractionOutcome.Cancelled<R>(checked.reason())
        }
    fun merge(request: ExtractionRequestSet?, submitted: List<ProviderExtractionReport>?,
        limits: ExtractionLimits, producer: () -> ExtractorBuildIdentity = { BuildIdentityProvider.current() },
    ): ExtractionOutcome<MergedReport> {
        if (request == null || submitted == null) return reject("request.invalid")
        val reports = try { java.util.List.copyOf(submitted) }
            catch (_: Exception) { return reject("object.invalid") }
        if (reports.isEmpty()) return reject("request.invalid")
        val checkpoint = OperationCheckpoint()
        return try {
            checkpoint.check()
            RequestValidator.validate(request, limits)?.let { return reject(it.value()) }
            val submittedByIdentity = java.util.IdentityHashMap<ProviderExtractionReport, Boolean>()
            val providers = ArrayList<ProviderReport>()
            var sources = 0L
            var observations = 0L
            var diagnostics = 0L
            var supports = 0L
            val candidateCounts = HashMap<String, Int>()
            for (report in reports) {
                checkpoint.check()
                if (submittedByIdentity.put(report, true) != null) return reject("report.duplicate")
                if (report.request() != request || report.producer() != report.provider().producer())
                    return reject("expectation.mismatch")
                for (provider in report.providers()) {
                    val expected = RequestValidator.expected(request, provider.kind())
                    if (expected.isEmpty() ||
                        !ProviderReportContractValidator.valid(request, provider))
                        return if (provider.kind() == ProviderKind.ARM64_DISASSEMBLY)
                            failed("provider.contract_violation") else reject("provider.contract_violation")
                    providers += provider
                    sources += provider.sources().size
                    diagnostics += provider.diagnostics().size
                    for (source in provider.sources()) {
                        observations += source.observations().size
                        for (observation in source.observations()) if (observation is ProviderObservation.Candidate) {
                            val count = candidateCounts.merge(observation.factKey(), 1, Int::plus)!!
                            if (count > limits.maxCandidatesPerFact()) return reject("object.limit")
                            val pending = ArrayDeque<Pair<SupportObservation, Int>>()
                            observation.supports().forEach { pending.add(it to 1) }
                            while (pending.isNotEmpty()) {
                                val (support, depth) = pending.removeLast()
                                if (++supports > limits.maxEvidenceDependencies() ||
                                    depth > limits.maxExpressionDepth()) return reject("object.limit")
                                support.supports().forEach { pending.add(it to depth + 1) }
                                if (support.dependencyLink().isPresent) {
                                    val evidence = support.dependencyLink().get().candidate().evidence()
                                    supports += evidence.size
                                    if (supports > limits.maxEvidenceDependencies()) return reject("object.limit")
                                    evidence.forEach { item -> item.supports().forEach {
                                        pending.add(it to depth + 1)
                                    } }
                                }
                            }
                        }
                    }
                    if (providers.size > limits.maxProviders() || sources > limits.maxRootArtifacts() ||
                        observations > limits.maxProviderObservations() ||
                        diagnostics > limits.maxDiagnostics()) return reject("object.limit")
                }
            }
            val facts = EvidenceReconciler.reconcile(request, providers, limits, checkpoint)
            checkpoint.check()
            ExtractionOutcome.Completed(MergedReport(request, producer(), facts, providers))
        } catch (stopped: OperationStop) {
            ExtractionOutcome.Cancelled<MergedReport>(stopped.reason)
        } catch (_: EvidenceReconciler.LimitExceeded) {
            reject("object.limit")
        } catch (_: Exception) {
            try { checkpoint.check() } catch (stopped: OperationStop) {
                return ExtractionOutcome.Cancelled<MergedReport>(stopped.reason)
            }
            failed("reconciliation.exception")
        }
    }

    private fun reject(detail: String): ExtractionOutcome.Rejected<MergedReport> =
        ExtractionOutcome.Rejected<MergedReport>(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    private fun failed(detail: String): ExtractionOutcome.Failed<MergedReport> =
        ExtractionOutcome.Failed<MergedReport>(FailureStage.RECONCILIATION,
            ExtractionFailure(StableCode("reconciliation.failed"), StableCode(detail)))
}
