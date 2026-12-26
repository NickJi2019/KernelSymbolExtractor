/*
 * Converts parsed symbol data into provider observations for exact-address and neighboring-symbol
 * probes.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolEntry
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolSourceData
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe

/**
 * Provides symbol facts from parsed entries, preserving evidence and resolving text-relative
 * addresses against `_text`.
 */
internal object SymbolEvidenceProvider {
    private val hard =
        setOf(SourceState.SOURCE_CORRUPT, SourceState.SYMBOL_AMBIGUOUS, SourceState.LIMIT_EXCEEDED)

    /** Builds symbol observations for requested probes under candidate and observation limits. */
    fun collect(
        data: SymbolSourceData,
        probes: List<RequestedProbe>,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint,
        producer: ExtractorBuildIdentity
    ): ProviderReport {
        val observations = ArrayList<ProviderObservation>()
        val byName = data.entries.groupBy { it.name }
        val anchors =
            byName["_text"]
                .orEmpty()
                .filter { !it.absolute && it.address != 0L }
                .map { it.address }
                .distinct()
        try {
            for (requested in probes) {
                checkpoint.check()
                if (requested.probe is ProbeSpec.SymbolNeighbor) {
                    observations += neighbor(data, requested.key, requested.probe, anchors)
                    continue
                }
                val probe = requested.probe as ProbeSpec.SymbolAddress
                val key = requested.key
                /**
                 * Builds an unavailable observation for one symbol probe with the supplied reason.
                 */
                fun unavailable(reason: String) =
                    ProviderObservation.Unavailable(key, probe, StableCode(reason))
                when {
                    data.state in hard ->
                        observations +=
                            ProviderObservation.Failed(key, probe, StableCode(data.reason))

                    data.state != SourceState.READY -> observations += unavailable(data.reason)
                    probe.requestedSpace() == AddressSpace.IMAGE_RELATIVE ||
                        probe.requestedSpace() == AddressSpace.PHYSICAL ||
                        (probe.requestedSpace() != AddressSpace.TEXT_RELATIVE &&
                            probe.requestedSpace() != data.addressSpace) ->
                        observations += unavailable("symbol.space_unavailable")

                    else -> {
                        val matches = byName[probe.symbolName()].orEmpty()
                        val filtered =
                            matches.filter { SymbolSelectionRules.filter(it, probe.filter()) }
                        val usable =
                            filtered
                                .filter { !it.absolute && it.address != 0L }
                                .distinctBy { it.address }
                        if (usable.isEmpty()) {
                            observations +=
                                when {
                                    filtered.isEmpty() ->
                                        ProviderObservation.Miss(
                                            key, probe, StableCode("symbol.not_found"))

                                    filtered.any { it.absolute } ->
                                        unavailable("symbol.absolute_or_percpu")
                                    data.addressSpace == AddressSpace.RUNTIME_VIRTUAL ->
                                        unavailable("symbol.address_redacted")

                                    else -> unavailable("symbol.zero_address")
                                }
                            continue
                        }
                        if (probe.requestedSpace() == AddressSpace.TEXT_RELATIVE &&
                            anchors.size != 1) {
                            observations += unavailable("symbol.text_anchor_unavailable")
                            continue
                        }
                        if (probe.requestedSpace() == AddressSpace.TEXT_RELATIVE &&
                            usable.any {
                                java.lang.Long.compareUnsigned(it.address, anchors.single()) < 0
                            }) {
                            observations += unavailable("symbol.text_anchor_unavailable")
                            continue
                        }
                        var emitted = 0
                        for (entry in usable) {
                            checkpoint.check()
                            val address =
                                if (probe.requestedSpace() == AddressSpace.TEXT_RELATIVE) {
                                    entry.address
                                        .toULong()
                                        .minus(anchors.single().toULong())
                                        .toLong()
                                } else entry.address
                            val supports =
                                if (probe.requestedSpace() == AddressSpace.TEXT_RELATIVE) {
                                    val anchor =
                                        byName["_text"]!!.first {
                                            !it.absolute && it.address == anchors.single()
                                        }
                                    entry.supports +
                                        SupportObservation(
                                            FactQuery.symbol("_text", data.addressSpace),
                                            FactValue.AddressValue(
                                                UInt64.fromBits(anchor.address), data.addressSpace),
                                            EvidenceMethod.forQuery(
                                                ProviderKind.SYMBOL,
                                                FactQuery.symbol("_text", data.addressSpace)),
                                            anchor.location,
                                            emptyList())
                                } else entry.supports
                            observations +=
                                ProviderObservation.Candidate(
                                    key,
                                    probe,
                                    FactValue.AddressValue(
                                        UInt64.fromBits(address), probe.requestedSpace()),
                                    entry.location,
                                    supports)
                            if (++emitted > limits.maxCandidatesPerFact())
                                throw EvidenceReconciler.LimitExceeded()
                        }
                        if (emitted == 0)
                            observations += unavailable("symbol.text_anchor_unavailable")
                    }
                }
                if (observations.size.toLong() > limits.maxProviderObservations())
                    throw EvidenceReconciler.LimitExceeded()
            }
        } catch (_: EvidenceReconciler.LimitExceeded) {
            return collect(
                data.copy(
                    state = SourceState.LIMIT_EXCEEDED,
                    reason = "symbol.evidence_limit",
                    entries = emptyList()),
                probes,
                limits,
                checkpoint,
                producer)
        }
        val source =
            SourceReport(
                data.sourceKind,
                data.format,
                data.state,
                data.sourceSize?.let(UInt64::fromBits),
                StableCode(data.reason),
                data.steps,
                observations)
        val terminal =
            when {
                data.state in hard -> ProviderTerminalState.FAILED
                data.state == SourceState.READY -> ProviderTerminalState.COMPLETED
                else -> ProviderTerminalState.NOT_APPLICABLE
            }
        return ProviderReport(
            ProviderKind.SYMBOL,
            terminal,
            StableCode(
                when (terminal) {
                    ProviderTerminalState.FAILED -> "symbol.parse_failed"
                    ProviderTerminalState.COMPLETED -> "provider.completed"
                    ProviderTerminalState.NOT_APPLICABLE -> "symbol.unavailable"
                }),
            producer,
            emptyList(),
            listOf(source))
    }

    /** Finds the closest eligible symbol before or after a target address. */
    private fun neighbor(
        data: SymbolSourceData,
        key: String,
        probe: ProbeSpec.SymbolNeighbor,
        anchors: List<Long>
    ): ProviderObservation {
        /** Builds an unavailable result for a neighbor probe with the supplied reason. */
        fun unavailable(reason: String) =
            ProviderObservation.Unavailable(key, probe, StableCode(reason))
        if (data.state in hard)
            return ProviderObservation.Failed(key, probe, StableCode(data.reason))
        if (data.state != SourceState.READY) return unavailable(data.reason)
        if (probe.space() != data.addressSpace && probe.space() != AddressSpace.TEXT_RELATIVE)
            return unavailable("symbol.space_unavailable")
        if (probe.space() == AddressSpace.TEXT_RELATIVE && anchors.size != 1)
            return unavailable("symbol.text_anchor_unavailable")
        val anchor = anchors.singleOrNull()
        val eligible =
            data.entries.mapNotNull { entry ->
                if (entry.absolute ||
                    entry.address == 0L ||
                    !SymbolSelectionRules.filter(entry, probe.filter()))
                    return@mapNotNull null
                val coordinate =
                    if (probe.space() == AddressSpace.TEXT_RELATIVE) {
                        if (java.lang.Long.compareUnsigned(entry.address, anchor!!) < 0)
                            return@mapNotNull null
                        entry.address.toULong().minus(anchor.toULong()).toLong()
                    } else entry.address
                val compare = java.lang.Long.compareUnsigned(coordinate, probe.target().toBits())
                if (probe.direction() == SymbolNeighborDirection.BEFORE && compare >= 0 ||
                    probe.direction() == SymbolNeighborDirection.AFTER && compare <= 0)
                    return@mapNotNull null
                coordinate to entry
            }
        if (eligible.isEmpty())
            return ProviderObservation.Miss(key, probe, StableCode("symbol.neighbor_not_found"))
        val best =
            eligible
                .map { it.first }
                .reduce { left, right ->
                    val compare = java.lang.Long.compareUnsigned(left, right)
                    if (probe.direction() == SymbolNeighborDirection.BEFORE) {
                        if (compare >= 0) left else right
                    } else if (compare <= 0) left else right
                }
        val aliases =
            eligible
                .filter { it.first == best }
                .map { it.second }
                .sortedWith(compareBy<SymbolEntry> { it.name }.thenBy { data.entries.indexOf(it) })
        val value =
            FactValue.SymbolNeighborValue(
                UInt64.fromBits(best),
                probe.space(),
                aliases.map {
                    FactValue.SymbolNeighborValue.Alias(
                        it.name,
                        it.category,
                        java.util.Optional.ofNullable(it.rawType),
                        java.util.Optional.ofNullable(it.size?.let(UInt64::fromBits)))
                })
        return ProviderObservation.Candidate(
            key, probe, value, aliases.first().location, emptyList())
    }
}
