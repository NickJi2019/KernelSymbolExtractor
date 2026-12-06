package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe

internal class UnrepresentableBtfCount : RuntimeException()

/** Parses the submitted BTF bytes inside this call and emits one provider report. */
internal object BtfEvidenceProvider {
    private data class Parsed(val material: BtfMaterial, val state: SourceState,
        val reason: StableCode, val index: BtfIndex?)

    fun collect(materials: List<BtfMaterial>, probes: List<RequestedProbe>,
        limits: ExtractionLimits, checkpoint: OperationCheckpoint,
        producer: ExtractorBuildIdentity): ProviderReport {
        val minimumObservations = try {
            Math.multiplyExact(materials.size.toLong(), probes.size.toLong())
        } catch (_: ArithmeticException) { throw UnrepresentableBtfCount() }
        checkedObservationTotal(0L, minimumObservations, limits.maxProviderObservations())
        val parsed = materials.map { material ->
            checkpoint.check()
            if (material.state() != SourceState.READY)
                Parsed(material, material.state(), material.reasonCode(), null)
            else try {
                val buffer = material.data().asReadOnlyBuffer()
                val endianness = if (material.target() == BtfTarget.AARCH64_LE)
                    Endianness.LITTLE else Endianness.BIG
                Parsed(material, SourceState.READY, material.reasonCode(),
                    BtfIndex.parse(BtfByteReader.Memory(buffer, endianness), endianness,
                        limits, checkpoint, true))
            } catch (problem: BtfProblem) {
                Parsed(material, if (problem.code == "btf.limit_exceeded") SourceState.LIMIT_EXCEEDED
                    else SourceState.BTF_CORRUPT, StableCode(problem.code), null)
            }
        }
        val hard = setOf(SourceState.BTF_CORRUPT, SourceState.BTF_AMBIGUOUS,
            SourceState.TARGET_MISMATCH, SourceState.LIMIT_EXCEEDED)
        val firstHard = parsed.firstOrNull { it.state in hard }
        if (firstHard != null) {
            val sources = parsed.map { item ->
                val observations: List<ProviderObservation> = probes.map { requested ->
                    if (item.state in hard)
                        ProviderObservation.Failed(requested.key, requested.probe, item.reason)
                    else ProviderObservation.Unavailable(requested.key, requested.probe, item.reason)
                }
                source(item, observations)
            }
            return ProviderReport(ProviderKind.BTF, ProviderTerminalState.FAILED,
                firstHard.reason, producer, emptyList(), sources)
        }
        if (parsed.none { it.state == SourceState.READY }) {
            val sources = parsed.map { item -> source(item, probes.map { requested ->
                ProviderObservation.Unavailable(requested.key, requested.probe, item.reason)
            }) }
            return ProviderReport(ProviderKind.BTF, ProviderTerminalState.NOT_APPLICABLE,
                StableCode("btf.no_table"), producer, emptyList(), sources)
        }

        var observationTotal = 0L
        val candidateCounts = HashMap<String, Long>()
        var failed = false
        val sources = parsed.map { item ->
            checkpoint.check()
            val observations = ArrayList<ProviderObservation>()
            var sourceProblem: String? = null
            if (item.index == null) {
                for (requested in probes) observations += ProviderObservation.Unavailable(
                    requested.key, requested.probe, item.reason)
            } else for (requested in probes) {
                checkpoint.check()
                if (requested.probe is ProbeSpec.BtfStructLayout) {
                    val probe = requested.probe as ProbeSpec.BtfStructLayout
                    try {
                        val layout = item.index.structLayout(probe.typeName(), checkpoint)
                        if (layout == null) observations += ProviderObservation.Miss(requested.key,
                            probe, StableCode("btf.not_found"))
                        else observations += ProviderObservation.Candidate(requested.key, probe,
                            FactValue.StructLayoutValue(layout.layout),
                            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(layout.recordOffset),
                                UInt64.fromBits(layout.recordLength.toLong())), emptyList())
                    } catch (problem: BtfProblem) {
                        failed = true
                        if (problem.code == "btf.ambiguous") sourceProblem = problem.code
                        observations += ProviderObservation.Failed(requested.key, probe,
                            StableCode(problem.code))
                    }
                    continue
                }
                val found = try {
                    when (val probe = requested.probe) {
                        is ProbeSpec.MemberOffset -> item.index.memberOffsets(
                            probe.typeName(), probe.memberPath(), limits.maxCandidatesPerFact(), checkpoint)
                        is ProbeSpec.BtfMemberOffset -> item.index.memberOffsets(
                            probe.typeName(), probe.memberPath(), limits.maxCandidatesPerFact(), checkpoint)
                        is ProbeSpec.BtfTypeSize -> item.index.typeSizes(
                            probe.typeName(), limits.maxCandidatesPerFact(), checkpoint)
                        is ProbeSpec.BtfEnumValue -> item.index.enumValues(
                            probe.typeName(), probe.memberName(), limits.maxCandidatesPerFact(), checkpoint)
                        else -> throw BtfProblem("btf.malformed")
                    }
                } catch (problem: BtfProblem) {
                    failed = true
                    if (problem.code == "btf.ambiguous") sourceProblem = problem.code
                    observations += ProviderObservation.Failed(requested.key, requested.probe,
                        StableCode(problem.code))
                    continue
                }
                if (found.isEmpty()) observations += ProviderObservation.Miss(requested.key,
                    requested.probe, StableCode("btf.not_found"))
                else {
                    val total = checkedCandidateTotal(candidateCounts[requested.key] ?: 0L,
                        found.size.toLong(), limits.maxCandidatesPerFact())
                    candidateCounts[requested.key] = total
                    for (value in found) {
                        val factValue: FactValue = when (requested.probe) {
                            is ProbeSpec.MemberOffset, is ProbeSpec.BtfMemberOffset -> FactValue.OffsetValue(
                                UInt64.fromBits(value.value), OffsetBase.STRUCT_MEMBER)
                            is ProbeSpec.BtfTypeSize -> FactValue.OffsetValue(
                                UInt64.fromBits(value.value), OffsetBase.TYPE_SIZE)
                            else -> FactValue.SignedValue(value.value)
                        }
                        observations += ProviderObservation.Candidate(requested.key, requested.probe,
                            factValue, EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(value.recordOffset),
                                UInt64.fromBits(value.recordLength.toLong())), emptyList())
                    }
                }
            }
            val sourceObservations = if (sourceProblem == null) observations else
                probes.map { ProviderObservation.Failed(it.key, it.probe, StableCode(sourceProblem)) }
            observationTotal = checkedObservationTotal(observationTotal, sourceObservations.size.toLong(),
                limits.maxProviderObservations())
            if (sourceProblem == null) source(item, sourceObservations)
            else source(item.copy(state = if (sourceProblem == "btf.ambiguous")
                SourceState.BTF_AMBIGUOUS else SourceState.BTF_CORRUPT,
                reason = StableCode(sourceProblem)), sourceObservations)
        }
        return ProviderReport(ProviderKind.BTF,
            if (failed) ProviderTerminalState.FAILED else ProviderTerminalState.COMPLETED,
            StableCode(if (failed) "btf.probe_failed" else "provider.completed"),
            producer, emptyList(), sources)
    }

    private fun source(item: Parsed, observations: List<ProviderObservation>): SourceReport =
        SourceReport(item.material.sourceKind(), item.material.detectedFormat(), item.state,
            item.material.sourceByteCount(), item.reason,
            item.material.conversionSteps(), observations)

    internal fun checkedObservationTotal(current: Long, increment: Long, limit: Long): Long {
        val total = try { Math.addExact(current, increment) }
            catch (_: ArithmeticException) { throw UnrepresentableBtfCount() }
        if (total > limit) throw EvidenceReconciler.LimitExceeded()
        return total
    }

    internal fun checkedCandidateTotal(current: Long, increment: Long, limit: Int): Long {
        val total = try { Math.addExact(current, increment) }
            catch (_: ArithmeticException) { throw UnrepresentableBtfCount() }
        if (total > Int.MAX_VALUE.toLong()) throw UnrepresentableBtfCount()
        if (total > limit.toLong()) throw EvidenceReconciler.LimitExceeded()
        return total
    }
}
