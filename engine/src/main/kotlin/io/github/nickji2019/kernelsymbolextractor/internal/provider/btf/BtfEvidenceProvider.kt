/*
 * Collects requested BTF facts across parsed source occurrences and builds provider observations.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.input.ResolvedBtfOccurrence
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe

/** Signals that a BTF count cannot be represented by the provider's result model. */
internal class UnrepresentableBtfCount : RuntimeException()

/** Parses the submitted BTF bytes inside this call and emits one provider report. */
internal object BtfEvidenceProvider {
    /**
     * Pairs a BTF source material with its parse state, reason, optional index, and damage details.
     */
    private data class Parsed(
        val material: BtfMaterial,
        val state: SourceState,
        val reason: StableCode,
        val index: BtfIndex?,
        val damage: DamageObservation? = null
    )

    /** Parses BTF materials and produces observations for the requested probes. */
    fun collect(
        materials: List<BtfMaterial>,
        probes: List<RequestedProbe>,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint,
        producer: ExtractorBuildIdentity,
        metrics: BtfScanMetrics? = null
    ): ProviderReport =
        collectOccurrences(
            materials.map(::ResolvedBtfOccurrence), probes, limits, checkpoint, producer, metrics)

    /**
     * Collects facts from resolved BTF occurrences while preserving each occurrence as a source
     * report.
     */
    internal fun collectOccurrences(
        occurrences: List<ResolvedBtfOccurrence>,
        probes: List<RequestedProbe>,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint,
        producer: ExtractorBuildIdentity,
        metrics: BtfScanMetrics? = null
    ): ProviderReport {
        val materials = occurrences.map { it.material }
        val minimumObservations =
            try {
                Math.multiplyExact(materials.size.toLong(), probes.size.toLong())
            } catch (_: ArithmeticException) {
                throw UnrepresentableBtfCount()
            }
        checkedObservationTotal(0L, minimumObservations, limits.maxProviderObservations())
        val parsed =
            occurrences.map { occurrence ->
                val material = occurrence.material
                checkpoint.check()
                if (material.state() != SourceState.READY)
                    Parsed(
                        material,
                        if (material.state() == SourceState.PARTIAL && occurrence.damage == null)
                            SourceState.BTF_CORRUPT
                        else material.state(),
                        if (material.state() == SourceState.PARTIAL && occurrence.damage == null)
                            StableCode("btf.damage_unavailable")
                        else material.reasonCode(),
                        null,
                        occurrence.damage)
                else
                    try {
                        val buffer = material.data().asReadOnlyBuffer()
                        val endianness =
                            if (material.target() == BtfTarget.AARCH64_LE) Endianness.LITTLE
                            else Endianness.BIG
                        val index =
                            BtfIndex.parse(
                                BtfByteReader.Memory(buffer, endianness, metrics),
                                endianness,
                                limits,
                                checkpoint,
                                true,
                                allowPartialPrefix = true)
                        val suffix = index.unknownSuffix
                        val damage = if (index.hasDamage) index.damageObservation() else null
                        Parsed(
                            material,
                            if (index.hasDamage) SourceState.PARTIAL else SourceState.READY,
                            StableCode(
                                suffix?.reason
                                    ?: index.recordFaults.values.firstOrNull()?.reason
                                    ?: material.reasonCode().value()),
                            index,
                            damage)
                    } catch (problem: BtfProblem) {
                        val state =
                            if (problem.code == "btf.limit_exceeded") SourceState.LIMIT_EXCEEDED
                            else SourceState.BTF_CORRUPT
                        val byteCount = material.data().asReadOnlyBuffer().remaining().toLong()
                        val unknown =
                            if (problem.checkedRanges.isEmpty() &&
                                problem.unknownRanges.isEmpty() &&
                                byteCount > 0L)
                                listOf(BtfByteSpan(0, byteCount))
                            else problem.unknownRanges

                        /** Converts damaged BTF byte spans into provider damage observations. */
                        fun damageRanges(spans: List<BtfByteSpan>) =
                            spans.map { span ->
                                val end = Math.addExact(span.offset, span.length)
                                DamageRange(
                                    CheckedInterval(
                                        UInt64.fromBits(span.offset), UInt64.fromBits(end)),
                                    EvidenceLocation.ArtifactByteRange(
                                        UInt64.fromBits(span.offset), UInt64.fromBits(span.length)))
                            }

                        val damage =
                            if (state == SourceState.BTF_CORRUPT)
                                DamageObservation(
                                    StableCode(problem.code),
                                    damageRanges(problem.checkedRanges),
                                    damageRanges(unknown))
                            else null
                        Parsed(material, state, StableCode(problem.code), null, damage)
                    }
            }
        val hard = setOf(SourceState.BTF_AMBIGUOUS, SourceState.LIMIT_EXCEEDED)
        val firstHard = parsed.firstOrNull { it.state in hard }
        if (firstHard != null) {
            val sources =
                parsed.map { item ->
                    val observations: List<ProviderObservation> =
                        probes.map { requested ->
                            if (item.state in hard)
                                ProviderObservation.Failed(
                                    requested.key, requested.probe, item.reason)
                            else
                                ProviderObservation.Unavailable(
                                    requested.key, requested.probe, item.reason)
                        }
                    source(item, observations)
                }
            return ProviderReport(
                ProviderKind.BTF,
                ProviderTerminalState.FAILED,
                firstHard.reason,
                producer,
                emptyList(),
                sources)
        }
        if (parsed.none { it.index != null }) {
            val sources =
                parsed.map { item ->
                    source(
                        item,
                        probes.map { requested ->
                            ProviderObservation.Unavailable(
                                requested.key, requested.probe, item.reason)
                        })
                }
            val scannedOccurrence =
                parsed.any {
                    it.state == SourceState.PARTIAL && it.damage != null ||
                        it.state == SourceState.TARGET_MISMATCH ||
                        it.state == SourceState.BTF_CORRUPT
                }
            return ProviderReport(
                ProviderKind.BTF,
                if (scannedOccurrence) ProviderTerminalState.COMPLETED
                else ProviderTerminalState.NOT_APPLICABLE,
                StableCode(if (scannedOccurrence) "provider.completed" else "btf.no_table"),
                producer,
                emptyList(),
                sources)
        }

        var observationTotal = 0L
        val candidateCounts = HashMap<String, Long>()
        var failed = false
        val sources =
            parsed.map { item ->
                checkpoint.check()
                val observations = ArrayList<ProviderObservation>()
                if (item.index == null) {
                    for (requested in probes) observations +=
                        ProviderObservation.Unavailable(requested.key, requested.probe, item.reason)
                } else
                    for (requested in probes) {
                        checkpoint.check()
                        if (requested.probe is ProbeSpec.BtfStructLayout) {
                            val probe = requested.probe
                            try {
                                val layout = item.index.structLayout(probe.typeName(), checkpoint)
                                val uncertain = item.index.hasRelevantFault(probe)
                                if (layout == null)
                                    observations +=
                                        if (item.index.unknownSuffix != null || uncertain)
                                            ProviderObservation.Unavailable(
                                                requested.key,
                                                probe,
                                                StableCode("btf.unknown_suffix"))
                                        else
                                            ProviderObservation.Miss(
                                                requested.key, probe, StableCode("btf.not_found"))
                                else if (item.state == SourceState.PARTIAL) {
                                    val closureValid =
                                        try {
                                            item.index.validateRecoveryTypeName(
                                                probe.typeName(), checkpoint)
                                            true
                                        } catch (_: BtfProblem) {
                                            false
                                        }
                                    if (closureValid)
                                        observations +=
                                            ProviderObservation.RecoveryCandidate(
                                                requested.key,
                                                probe,
                                                FactValue.StructLayoutValue(layout.layout),
                                                EvidenceLocation.ArtifactByteRange(
                                                    UInt64.fromBits(layout.recordOffset),
                                                    UInt64.fromBits(layout.recordLength.toLong())),
                                                if (uncertain) RecoveryStatus.UNIQUENESS_UNRESOLVED
                                                else RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE,
                                                item.damage ?: throw BtfProblem("btf.malformed"))
                                    else
                                        observations +=
                                            ProviderObservation.Unavailable(
                                                requested.key,
                                                probe,
                                                StableCode("btf.recovery_unproven"))
                                } else
                                    observations +=
                                        ProviderObservation.Candidate(
                                            requested.key,
                                            probe,
                                            FactValue.StructLayoutValue(layout.layout),
                                            EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(layout.recordOffset),
                                                UInt64.fromBits(layout.recordLength.toLong())),
                                            emptyList())
                            } catch (problem: BtfProblem) {
                                observations +=
                                    if (item.state == SourceState.PARTIAL)
                                        ProviderObservation.Unavailable(
                                            requested.key,
                                            probe,
                                            StableCode("btf.recovery_unproven"))
                                    else
                                        ProviderObservation.Failed(
                                            requested.key, probe, StableCode(problem.code))
                            }
                            continue
                        }
                        val found =
                            try {
                                when (val probe = requested.probe) {
                                    is ProbeSpec.MemberOffset ->
                                        item.index.memberOffsets(
                                            probe.typeName(),
                                            probe.memberPath(),
                                            limits.maxCandidatesPerFact(),
                                            checkpoint,
                                            item.state == SourceState.PARTIAL)

                                    is ProbeSpec.BtfMemberOffset ->
                                        item.index.memberOffsets(
                                            probe.typeName(),
                                            probe.memberPath(),
                                            limits.maxCandidatesPerFact(),
                                            checkpoint,
                                            item.state == SourceState.PARTIAL)

                                    is ProbeSpec.BtfTypeSize ->
                                        item.index.typeSizes(
                                            probe.typeName(),
                                            limits.maxCandidatesPerFact(),
                                            checkpoint,
                                            item.state == SourceState.PARTIAL)

                                    is ProbeSpec.BtfEnumValue ->
                                        item.index.enumValues(
                                            probe.typeName(),
                                            probe.memberName(),
                                            limits.maxCandidatesPerFact(),
                                            checkpoint,
                                            item.state == SourceState.PARTIAL)

                                    else -> throw BtfProblem("btf.malformed")
                                }
                            } catch (problem: BtfProblem) {
                                observations +=
                                    ProviderObservation.Failed(
                                        requested.key, requested.probe, StableCode(problem.code))
                                continue
                            }
                        val uncertain = item.index.hasRelevantFault(requested.probe)
                        if (found.isEmpty())
                            observations +=
                                if (item.index.unknownSuffix != null || uncertain)
                                    ProviderObservation.Unavailable(
                                        requested.key,
                                        requested.probe,
                                        StableCode("btf.unknown_suffix"))
                                else
                                    ProviderObservation.Miss(
                                        requested.key, requested.probe, StableCode("btf.not_found"))
                        else {
                            var relevantDamage = uncertain || item.index.unknownSuffix != null
                            val recoveryFound =
                                if (item.state != SourceState.PARTIAL) found
                                else
                                    found.filter { value ->
                                        try {
                                            item.index.validateRecoveryClosure(
                                                value.typeId, checkpoint)
                                            true
                                        } catch (_: BtfProblem) {
                                            relevantDamage = true
                                            false
                                        }
                                    }
                            if (item.state == SourceState.PARTIAL && recoveryFound.size > 1)
                                relevantDamage = true
                            if (recoveryFound.isEmpty() &&
                                item.state == SourceState.PARTIAL &&
                                relevantDamage) {
                                observations +=
                                    ProviderObservation.Unavailable(
                                        requested.key,
                                        requested.probe,
                                        StableCode("btf.recovery_unproven"))
                                continue
                            }
                            if (recoveryFound.isEmpty()) {
                                observations +=
                                    ProviderObservation.Miss(
                                        requested.key, requested.probe, StableCode("btf.not_found"))
                                continue
                            }
                            val total =
                                checkedCandidateTotal(
                                    candidateCounts[requested.key] ?: 0L,
                                    recoveryFound.size.toLong(),
                                    limits.maxCandidatesPerFact())
                            candidateCounts[requested.key] = total
                            for (value in recoveryFound) {
                                val factValue: FactValue =
                                    when (requested.probe) {
                                        is ProbeSpec.MemberOffset,
                                        is ProbeSpec.BtfMemberOffset ->
                                            FactValue.OffsetValue(
                                                UInt64.fromBits(value.value),
                                                OffsetBase.STRUCT_MEMBER)

                                        is ProbeSpec.BtfTypeSize ->
                                            FactValue.OffsetValue(
                                                UInt64.fromBits(value.value), OffsetBase.TYPE_SIZE)

                                        else -> FactValue.SignedValue(value.value)
                                    }
                                if (item.state == SourceState.PARTIAL) {
                                    observations +=
                                        ProviderObservation.RecoveryCandidate(
                                            requested.key,
                                            requested.probe,
                                            factValue,
                                            EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(value.recordOffset),
                                                UInt64.fromBits(value.recordLength.toLong())),
                                            if (relevantDamage || recoveryFound.size != 1)
                                                RecoveryStatus.UNIQUENESS_UNRESOLVED
                                            else RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE,
                                            item.damage ?: throw BtfProblem("btf.malformed"))
                                } else
                                    observations +=
                                        ProviderObservation.Candidate(
                                            requested.key,
                                            requested.probe,
                                            factValue,
                                            EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(value.recordOffset),
                                                UInt64.fromBits(value.recordLength.toLong())),
                                            emptyList())
                            }
                        }
                    }
                observationTotal =
                    checkedObservationTotal(
                        observationTotal,
                        observations.size.toLong(),
                        limits.maxProviderObservations())
                source(item, observations)
            }
        return ProviderReport(
            ProviderKind.BTF,
            if (failed) ProviderTerminalState.FAILED else ProviderTerminalState.COMPLETED,
            StableCode(if (failed) "btf.probe_failed" else "provider.completed"),
            producer,
            emptyList(),
            sources)
    }

    /** Builds a source report with observations and any recorded damage. */
    private fun source(item: Parsed, observations: List<ProviderObservation>): SourceReport =
        SourceReport(
            item.material.sourceKind(),
            item.material.detectedFormat(),
            item.state,
            item.material.sourceByteCount(),
            item.reason,
            item.material.conversionSteps(),
            observations,
            item.damage?.let(::listOf) ?: emptyList())

    /** Adds an observation count while enforcing arithmetic and configured limits. */
    internal fun checkedObservationTotal(current: Long, increment: Long, limit: Long): Long {
        val total =
            try {
                Math.addExact(current, increment)
            } catch (_: ArithmeticException) {
                throw UnrepresentableBtfCount()
            }
        if (total > limit) throw EvidenceReconciler.LimitExceeded()
        return total
    }

    /** Adds a candidate count while enforcing representability and per-fact limits. */
    internal fun checkedCandidateTotal(current: Long, increment: Long, limit: Int): Long {
        val total =
            try {
                Math.addExact(current, increment)
            } catch (_: ArithmeticException) {
                throw UnrepresentableBtfCount()
            }
        if (total > Int.MAX_VALUE.toLong()) throw UnrepresentableBtfCount()
        if (total > limit.toLong()) throw EvidenceReconciler.LimitExceeded()
        return total
    }
}
