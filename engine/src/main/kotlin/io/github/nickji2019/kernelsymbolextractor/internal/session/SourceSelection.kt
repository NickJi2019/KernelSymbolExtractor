package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.internal.input.SourceCapabilities
import java.util.IdentityHashMap

/** One invocation's declaration intersection. No source is acquired here. */
internal class SourceSelection(
    sources: List<KernelSource>,
    capabilities: (KernelSource) -> Set<SourceCapabilities>
) {
    data class Need(
        val operation: ProviderKind,
        val query: FactQuery<*>,
        val consumer: FactQuery<*>,
        val conditional: Boolean = false
    )

    /** Empty needs mean unselected. A failed or absent resource requires actual acquisition. */
    data class Root(val ordinal: Int, val needs: List<Need>)

    private class Declaration(
        val ordinal: Int,
        val source: KernelSource,
        val possible: Set<SourceCapabilities>
    ) {
        val needs = linkedSetOf<Need>()
    }

    private val roots = ArrayList<Declaration>()

    init {
        val seen = IdentityHashMap<KernelSource, Boolean>()
        sources.forEachIndexed { index, source ->
            if (seen.put(source, true) == null)
                roots.add(Declaration(index, source, capabilities(source)))
        }
    }

    /** Retain all eligible sources and all distinct consumers of a shared prerequisite. */
    fun bind(
        need: Need,
        accepts: Set<SourceCapabilities>,
        matches: (KernelSource) -> Boolean = { true }
    ): Boolean {
        var selected = false
        for (root in roots) {
            if (root.possible.any { it in accepts } && matches(root.source)) {
                root.needs.add(need)
                selected = true
            }
        }
        return selected
    }

    fun snapshot(): List<Root> =
        java.util.List.copyOf(roots.map { Root(it.ordinal, java.util.List.copyOf(it.needs)) })
}
