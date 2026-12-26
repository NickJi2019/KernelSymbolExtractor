/*
 * Plans the dependency-expanded analysis request used by extraction providers.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery

/** Plans exact hidden nodes and owner-specific dependency edges before any source opens. */
internal object QueryPlanner {
    /**
     * Builds a fact dependency graph by planning hidden queries for initialized objects and other
     * derived facts.
     */
    fun plan(caller: AnalysisRequest): FactDependencyGraph {
        val planned = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val hidden = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val callerQueries = caller.queries()
        val callerQuerySet = callerQueries.toHashSet()
        val edges = ArrayList<FactDependencyGraph.ObjectDependencyEdge>()
        callerQueries.forEach { query -> planned.putIfAbsent(query, query) }
        callerQueries.forEach { query ->
            if (query is FactQuery.InitializedObject) {
                val layout =
                    FactQuery.structLayout(query.scope(), query.typeName(), query.verification())
                val symbol =
                    FactQuery.symbol(
                        query.scope(),
                        query.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        query.verification())
                for ((dependency, kind) in
                    listOf(layout to FactKind.STRUCT_LAYOUT, symbol to FactKind.SYMBOL_LOOKUP)) {
                    val retained = planned.putIfAbsent(dependency, dependency) ?: dependency
                    hidden.putIfAbsent(retained, retained)
                    edges +=
                        FactDependencyGraph.ObjectDependencyEdge(
                            FactDependencyGraph.ObjectDependencyEdgeKey(query, kind),
                            FactDependencyGraph.DependencyNodeKey(retained))
                }
            }
            val physicalView =
                when (query) {
                    is FactQuery.PhysicalRegion -> query.view()
                    is FactQuery.KernelPhysicalLoad -> query.view()
                    is FactQuery.KernelPhysicalOffset -> query.view()
                    else -> null
                }
            if (physicalView != null) {
                val property =
                    FactQuery.deviceTreeProperty(physicalView, "/sw/uefi/uefiplat", "payload")
                val retained = planned.putIfAbsent(property, property) ?: property
                val alreadyCallerRequested = property in callerQuerySet
                if (!alreadyCallerRequested) hidden.putIfAbsent(retained, retained)
            }
        }
        return FactDependencyGraph(
            caller,
            AnalysisRequest(ArrayList(planned.values)),
            caller.queries(),
            ArrayList(hidden.values),
            edges)
    }
}
