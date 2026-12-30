/*
 * Plans the dependency-expanded analysis request used by extraction providers.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import java.util.function.BiConsumer

/** Plans exact hidden nodes and owner-specific dependency edges without reading sources. */
internal object QueryPlanner {
    fun plan(
        caller: AnalysisRequest,
        contribute: ((BiConsumer<FactQuery<*>, FactQuery<*>>) -> Unit)? = null
    ): FactDependencyGraph = describe(caller, contribute = contribute).ledger()

    /** Freeze the expansion before creating a writable ledger for the final input identities. */
    internal class Description(
        val caller: AnalysisRequest,
        private val planned: List<FactQuery<*>>,
        private val hidden: List<FactQuery<*>>,
        private val edges: List<FactDependencyGraph.ObjectDependencyEdge>
    ) {
        fun replacements(
            bound: AnalysisRequest,
            views: Map<DeviceTreeView, DeviceTreeView>
        ): Map<FactQuery<*>, FactQuery<*>> {
            if (bound === caller) return emptyMap()
            if (views.isEmpty()) {
                require(bound.queries().size == caller.queries().size &&
                    bound.queries().indices.all { bound.queries()[it] === caller.queries()[it] })
                return emptyMap()
            }
            // Object edges and rule prerequisites are source-independent. Only a hidden
            // physical-layout property can carry a view outside the caller prefix.
            val replacements = java.util.IdentityHashMap<FactQuery<*>, FactQuery<*>>()
            require(caller.queries().size == bound.queries().size)
            caller.queries().forEachIndexed { i, query ->
                if (query !== bound.queries()[i]) replacements[query] = bound.queries()[i]
            }
            for (query in hidden) {
                if (query is FactQuery.DeviceTreeProperty)
                    replacements[query] = FactQuery.DeviceTreeProperty(
                        query.scope(), views.getValue(query.view()), query.path(),
                        query.propertyName(), query.providers())
            }
            return replacements
        }

        fun ledger(
            bound: AnalysisRequest = caller,
            replacements: Map<FactQuery<*>, FactQuery<*>> = emptyMap()
        ): FactDependencyGraph {
            if (replacements.isEmpty())
                return FactDependencyGraph(bound, AnalysisRequest(planned), bound.queries(), hidden, edges)
            fun replace(query: FactQuery<*>) = replacements[query] ?: query
            return FactDependencyGraph(bound, AnalysisRequest(planned.map(::replace)),
                bound.queries(), hidden.map(::replace), edges)
        }
    }

    /** Append contributed dependencies after built-in edges, before constructing the ledger. */
    fun describe(
        caller: AnalysisRequest,
        eligible: ((FactQuery<*>) -> Boolean)? = null,
        onDependency: ((FactQuery<*>, FactQuery<*>) -> Unit)? = null,
        contribute: ((BiConsumer<FactQuery<*>, FactQuery<*>>) -> Unit)?
    ): Description {
        val planned = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val hidden = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val callerQueries = caller.queries()
        val callerQuerySet = callerQueries.toHashSet()
        val edges = ArrayList<FactDependencyGraph.ObjectDependencyEdge>()
        callerQueries.forEach { query -> planned.putIfAbsent(query, query) }
        callerQueries.forEach { query ->
            if (eligible?.invoke(query) == false) return@forEach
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
                    onDependency?.invoke(query, retained)
                    edges +=
                        FactDependencyGraph.ObjectDependencyEdge(
                            FactDependencyGraph.ObjectDependencyEdgeKey(query, kind),
                            FactDependencyGraph.DependencyNodeKey(retained))
                }
            }
            val property = TreePropertyObservation.physicalDependency(query)
            if (property != null) {
                val retained = planned.putIfAbsent(property, property) ?: property
                onDependency?.invoke(query, retained)
                val alreadyCallerRequested = property in callerQuerySet
                if (!alreadyCallerRequested) hidden.putIfAbsent(retained, retained)
            }
        }
        contribute?.invoke { consumer, query ->
            val existing = planned.putIfAbsent(query, query)
            if (existing == null) hidden[query] = query
            onDependency?.invoke(consumer, existing ?: query)
        }
        return Description(caller, ArrayList(planned.values), ArrayList(hidden.values), edges)
    }
}
