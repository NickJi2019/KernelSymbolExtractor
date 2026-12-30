/*
 * Retains only exact-name entries and nearest address groups during one symbol source pass.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolEntry

/** Keeps requested exact names and nearest address groups during one source pass. */
internal class SymbolQueryCollector(
    private val probes: List<ProbeSpec>,
    private val sourceSpace: AddressSpace,
    textAnchor: Long?
) {
    private var textAnchor: Long? = textAnchor
    private val exact =
        probes.filterIsInstance<ProbeSpec.SymbolAddress>().map { it.symbolName() }.toSet()
    private val nearest =
        probes.filterIsInstance<ProbeSpec.SymbolNeighbor>().associateWith { Nearest(it) }
    private val named = ArrayList<SymbolEntry>()
    private var retainedTextAnchor = false

    /** Neighbor queries need every eligible address, regardless of its name. */
    val exactNamesOnly: Set<String>?
        get() = if (nearest.isEmpty()) exact else null

    /** Accepts a parsed symbol for exact-name retention and any active nearest-neighbor probe. */
    fun accept(entry: SymbolEntry) {
        if (entry.name in exact) {
            named += entry
        } else if (entry.name == "_text" &&
            !retainedTextAnchor &&
            !entry.absolute &&
            entry.address != 0L &&
            entry.address == textAnchor) {
            named += entry
            retainedTextAnchor = true
        }
        if (entry.absolute || entry.address == 0L) return
        for (selection in nearest.values) selection.accept(entry, sourceSpace, textAnchor)
    }

    /** Returns the retained exact-name entries and neighbor winners without duplicates. */
    fun entries(): List<SymbolEntry> = buildList {
        addAll(named)
        for (group in nearest.values) for (entry in group.entries) if (entry !in this) add(entry)
    }

    /** Sets the `_text` base used to compare text-relative neighbor addresses. */
    fun setTextAnchor(anchor: Long) {
        textAnchor = anchor
    }

    /**
     * Tracks the best eligible address and all entries tied at that distance for one neighbor
     * probe.
     */
    private class Nearest(private val probe: ProbeSpec.SymbolNeighbor) {
        var address: Long? = null
        val entries = ArrayList<SymbolEntry>()

        /**
         * Updates the neighbor's winning address group using the requested address space, filter,
         * and direction.
         */
        fun accept(entry: SymbolEntry, sourceSpace: AddressSpace, textAnchor: Long?) {
            if (!SymbolSelectionRules.filter(entry, probe.filter())) return
            val candidate =
                when {
                    probe.space() == sourceSpace -> entry.address
                    probe.space() == AddressSpace.TEXT_RELATIVE &&
                        textAnchor != null &&
                        java.lang.Long.compareUnsigned(entry.address, textAnchor) >= 0 ->
                        entry.address.toULong().minus(textAnchor.toULong()).toLong()

                    else -> return
                }
            val comparison = java.lang.Long.compareUnsigned(candidate, probe.target().toBits())
            if (probe.direction() == SymbolNeighborDirection.BEFORE && comparison >= 0 ||
                probe.direction() == SymbolNeighborDirection.AFTER && comparison <= 0)
                return
            val best = address
            if (best == null ||
                probe.direction() == SymbolNeighborDirection.BEFORE &&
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
