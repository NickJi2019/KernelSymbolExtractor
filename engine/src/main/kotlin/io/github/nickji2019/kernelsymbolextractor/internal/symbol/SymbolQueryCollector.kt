package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*

/** Keeps requested exact names and nearest address groups during one source pass. */
internal class SymbolQueryCollector(private val probes: List<ProbeSpec>,
    private val sourceSpace: AddressSpace, private val textAnchor: Long?) {
    private val exact = probes.filterIsInstance<ProbeSpec.SymbolAddress>()
        .map { it.symbolName() }.toSet()
    private val nearest = probes.filterIsInstance<ProbeSpec.SymbolNeighbor>()
        .associateWith { Nearest(it) }
    private val named = ArrayList<SymbolEntry>()

    fun accept(entry: SymbolEntry) {
        if (entry.name in exact || entry.name == "_text") named += entry
        if (entry.absolute || entry.address == 0L) return
        for (selection in nearest.values) selection.accept(entry, sourceSpace, textAnchor)
    }

    fun entries(): List<SymbolEntry> = buildList {
        addAll(named)
        for (group in nearest.values) for (entry in group.entries) if (entry !in this) add(entry)
    }

    private class Nearest(private val probe: ProbeSpec.SymbolNeighbor) {
        var address: Long? = null
        val entries = ArrayList<SymbolEntry>()

        fun accept(entry: SymbolEntry, sourceSpace: AddressSpace, textAnchor: Long?) {
            if (!SymbolSelectionRules.filter(entry, probe.filter())) return
            val candidate = when {
                probe.space() == sourceSpace -> entry.address
                probe.space() == AddressSpace.TEXT_RELATIVE && textAnchor != null &&
                    java.lang.Long.compareUnsigned(entry.address, textAnchor) >= 0 ->
                    entry.address.toULong().minus(textAnchor.toULong()).toLong()
                else -> return
            }
            val comparison = java.lang.Long.compareUnsigned(candidate, probe.target().toBits())
            if (probe.direction() == SymbolNeighborDirection.BEFORE && comparison >= 0 ||
                probe.direction() == SymbolNeighborDirection.AFTER && comparison <= 0) return
            val best = address
            if (best == null || probe.direction() == SymbolNeighborDirection.BEFORE &&
                java.lang.Long.compareUnsigned(candidate, best) > 0 ||
                probe.direction() == SymbolNeighborDirection.AFTER &&
                java.lang.Long.compareUnsigned(candidate, best) < 0) {
                address = candidate
                entries.clear()
            }
            if (address == candidate) entries += entry
        }
    }
}
