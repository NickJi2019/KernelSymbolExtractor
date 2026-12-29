package io.github.nickji2019.kernelsymbolextractor.internal.bridge

import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.internal.input.DirectResourceFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedOperation.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.SourceCapabilities
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfResourceSpec.Type
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtSelection
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleDemand
import io.github.nickji2019.kernelsymbolextractor.internal.session.DeviceTreeSelection
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph
import io.github.nickji2019.kernelsymbolextractor.internal.session.QueryPlanner
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceSelection
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceSelection.Need

/** One worker per root. Null identifies a shared directory failure. All child details stay on the owner. */
internal class ElfDemand(val types: Set<Type>) {
    val failureIndices = linkedMapOf<Type?, Int>()
}

/** Default bindings for declaration-only planning. Explicit prepared calls retain their own plan. */
@InternalEngineApi
internal class PreparedSelection private constructor(
    val graph: FactDependencyGraph,
    val codeDemands: List<CodeRuleDemand>,
    val roots: List<SourceSelection.Root>
) {
    private val elfDemands = arrayOfNulls<ElfDemand>(roots.size)

    fun prepare(
        index: Int,
        source: KernelSource,
        discoverImage: (PreparedResources, Arm64Image, OperationCheckpoint) -> Unit
    ): PreparationOutcome {
        val needs = roots[index].needs
        val symbols = needs.any { it.operation == NAMES.provider }
        if (source.kind() == SourceKind.ELF_VMLINUX) {
            val types = buildSet {
                if (symbols) add(Type.SYMBOLS)
                if (needs.any { it.operation == TYPES.provider }) add(Type.BTF)
            }
            elfDemands[index] = ElfDemand(types)
        }
        val trees = if (needs.any { it.operation == TREES.provider }) treeSelection(source, needs) else null
        return ResourcePreparation.prepareResources(
            source, ScratchImageFaults.NONE, DirectResourceFaults.NONE,
            if (symbols) discoverImage else null, elfDemands[index], trees)
    }

    private fun children(need: Need) = DeviceTreeSelection.selectedChildren(
        checkNotNull(DeviceTreeSelection.selectedView(need.query)))

    /** Use rebound children. Only acquisition is deduplicated, never the caller's overlay order. */
    private fun treeSelection(source: KernelSource, needs: List<Need>): FdtSelection {
        val indices = HashSet<Int>()
        val spans = HashSet<Pair<Long, Long>>()
        for (need in needs) {
            if (need.operation != TREES.provider) continue
            for (child in children(need)) {
                if (child.input().source() !== source) continue
                if (child.usesElfSpan()) spans.add(child.elfOffset().toBits() to child.elfTotalSize().toBits())
                else indices.add(child.childIndex())
            }
        }
        return FdtSelection(indices, spans)
    }

    /** Use actual view identities and the original declaration order when binding blobs. */
    fun requestedViews(): Set<DeviceTreeView> {
        val views = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<DeviceTreeView, Boolean>())
        for (query in graph.plannedRequest.queries()) {
            DeviceTreeSelection.selectedView(query)?.let(views::add)
        }
        return views
    }

    /** The high-level report also carries empty roots when there is no separate preparation list. */
    fun recordPreparation(index: Int, owner: PreparedResources) {
        val attempts = collectPreparation(index, owner)
        if (elfDemands[index] != null) return
        val needs = roots[index].needs
        if (needs.any { it.operation == TREES.provider }) {
            recordTreeFailures(needs, attempts)
            return
        }
        if (owner.resources().isNotEmpty()) return
        val bindings = needs.filter { it.operation != RULES.provider }
            .groupBy({ it.operation }, { it.query })
        for (attempt in attempts) graph.recordSelectedPreparation(attempt, bindings)
    }

    /** A ready sibling cannot cover a failed child. Root failures apply to all selected views. */
    private fun recordTreeFailures(needs: List<Need>, attempts: List<ResourceAttempt>) {
        if (attempts.all { it.state() == SourceState.READY }) return
        val root = attempts.first().root()
        val byChild = HashMap<Int, MutableList<FactQuery<*>>>()
        for (need in needs) {
            for (child in children(need)) {
                if (child.input().source() === root && !child.usesElfSpan())
                    byChild.getOrPut(child.childIndex()) { ArrayList() }.add(need.query)
            }
        }
        for (attempt in attempts) {
            if (attempt.state() == SourceState.READY) continue
            val ordinal = attempt.childIndex()
            val queries = if (ordinal == null) needs.map { it.query } else byChild[ordinal] ?: continue
            graph.recordSelectedPreparation(attempt, mapOf(TREES.provider to queries))
        }
    }

    /** Return every preparation detail separately, projecting missing table families once per root. */
    fun collectPreparation(index: Int, owner: PreparedResources): List<ResourceAttempt> {
        val attempts = owner.attempts()
        val demand = elfDemands[index] ?: return attempts
        for ((type, position) in demand.failureIndices) {
            val bindings = roots[index].needs.filter {
                when (it.operation) {
                    TYPES.provider -> type == null || type == Type.BTF
                    NAMES.provider -> type == null || type == Type.SYMBOLS
                    else -> false
                }
            }.groupBy({ it.operation }, { it.query })
            if (bindings.isNotEmpty()) graph.recordSelectedPreparation(attempts[position], bindings)
        }
        return attempts
    }

    /** Used before stable CLI paths exist. A template never owns a mutable ledger. */
    class Template(
        private val description: QueryPlanner.Description,
        private val codeDemands: List<CodeRuleDemand>,
        val roots: List<SourceSelection.Root>
    ) {
        fun selectedOrdinals(): List<Int> = roots.filter { it.needs.isNotEmpty() }.map { it.ordinal }

        fun bind(
            request: AnalysisRequest = description.caller,
            views: Map<DeviceTreeView, DeviceTreeView> = emptyMap()
        ): PreparedSelection {
            val replacements = description.replacements(request, views)
            val graph = description.ledger(request, replacements)
            if (replacements.isEmpty()) return PreparedSelection(graph, codeDemands, roots)
            val bound = roots.map { root ->
                if (root.needs.none { it.query in replacements || it.consumer in replacements }) root
                else root.copy(needs = java.util.List.copyOf(root.needs.map { need ->
                    val query = replacements[need.query] ?: need.query
                    val consumer = replacements[need.consumer] ?: need.consumer
                    if (query === need.query && consumer === need.consumer) need
                    else need.copy(query = query, consumer = consumer)
                }))
            }
            return PreparedSelection(graph, codeDemands, java.util.List.copyOf(bound))
        }
    }

    companion object {
        @JvmStatic
        @JvmOverloads
        fun plan(
            sources: List<KernelSource>,
            request: AnalysisRequest,
            rules: CodeRuleSet,
            mappedImages: Set<KernelSource> = emptySet()
        ): PreparedSelection = describe(sources, request, rules, mappedImages).bind()

        @JvmStatic
        fun describe(
            sources: List<KernelSource>,
            request: AnalysisRequest,
            rules: CodeRuleSet,
            mappedImages: Set<KernelSource>
        ): Template {
            val selection = SourceSelection(sources) { SourceCapabilities.of(it.kind()) }

            fun select(consumer: FactQuery<*>, query: FactQuery<*>) {
                if (supports(TYPES.provider, query))
                    selection.bind(Need(TYPES.provider, query, consumer), TYPES.resources)
                if (supports(NAMES.provider, query))
                    selection.bind(Need(NAMES.provider, query, consumer), NAMES.resources) {
                        acceptsSymbol(query, it.addressSpace().orElse(AddressSpace.STATIC_VIRTUAL))
                    }
                DeviceTreeSelection.selectedView(query)?.let { view ->
                    val children = DeviceTreeSelection.selectedChildren(view)
                    selection.bind(Need(TREES.provider, query, consumer), TREES.resources) { source ->
                        children.any {
                            it.input().source() === source &&
                                (source.kind() != SourceKind.RAW_FDT || it.childIndex() == 0)
                        }
                    }
                }
            }

            fun expand(query: FactQuery<*>): Boolean {
                if (supports(PHYSICAL.provider, query)) return true
                if (!supports(OBJECTS.provider, query)) return false
                if (query.scope() == FactScope.kernelImage() && mappedImages.isNotEmpty()) {
                    selection.bind(
                        Need(OBJECTS.provider, query, query, conditional = true), OBJECTS.resources
                    ) { it in mappedImages && SourceCapabilities.IMAGE in SourceCapabilities.of(it.kind()) }
                }
                // The ledger also consumes layout and symbol results without an Image mapping.
                return true
            }

            for (query in request.queries()) select(query, query)
            val codeDemands = CodeRuleDemand.select(request, rules)
            val description = QueryPlanner.describe(request, ::expand, ::select) { add ->
                for (demand in codeDemands) {
                    if (demand.matches().isEmpty()) continue
                    val caller = demand.query()
                    val work = Need(RULES.provider, caller, caller, conditional = true)
                    if (selection.bind(work, RULES.resources)) demand.contribute(add)
                }
            }
            return Template(description, codeDemands, selection.snapshot())
        }
    }
}
