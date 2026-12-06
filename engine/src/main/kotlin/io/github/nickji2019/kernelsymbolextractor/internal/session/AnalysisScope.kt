package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import java.util.IdentityHashMap
import java.util.function.Function
import java.util.function.BiFunction

/** One synchronous invocation owning separate material and fact graphs. */
internal class AnalysisScope(
    val callerRequest: AnalysisRequest,
    inputs: List<KernelInput>,
    scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
    imagePreparer: ImagePreparer,
) {
    val materialGraph = MaterialGraph(inputs, scratchFaults, imagePreparer)
    val factGraph = QueryPlanner.plan(callerRequest)
}

/** Owns roots, child conversion caches, terminals, and reverse cleanup for this invocation. */
internal class MaterialGraph(inputs: List<KernelInput>, private val scratchFaults: ScratchImageFaults,
    private val imagePreparer: ImagePreparer) {
    private val roots = IdentityHashMap<ArtifactSource, RootMaterial>()
    private val rootOrder = ArrayList<RootMaterial>()

    init {
        for (input in inputs) {
            var root = roots[input.source()]
            if (root == null) {
                root = RootMaterial(input.source(), scratchFaults, imagePreparer)
                roots[input.source()] = root
                rootOrder += root
            }
            root.addInput(input)
        }
    }

    fun <T> withOpenRoots(
        opener: (ArtifactSource, BiFunction<Any, Any, T>) -> T,
        action: Function<List<RootMaterial>, T>,
    ): T = openRootAt(opener, 0, ArrayList(), action)

    fun rootsInCallerOrder(): List<RootMaterial> = rootOrder.toList()

    private fun <T> openRootAt(opener: (ArtifactSource, BiFunction<Any, Any, T>) -> T,
        index: Int, opened: ArrayList<RootMaterial>,
        action: Function<List<RootMaterial>, T>): T {
        if (index == rootOrder.size) return action.apply(opened.toList())
        val root = rootOrder[index]
        return opener(root.source, java.util.function.BiFunction { reader, checkpoint ->
            root.bind(reader, checkpoint)
            opened += root
            try { openRootAt(opener, index + 1, opened, action) }
            finally {
                opened.removeAt(opened.lastIndex)
                root.closeChildren()
            }
        })
    }
}

/** One identity-owned root lease and its child material/cache lifecycle. */
class RootMaterial internal constructor(
    val source: ArtifactSource,
    private val scratchFaults: ScratchImageFaults,
    private val imagePreparer: ImagePreparer,
) {
    private val inputs = ArrayList<KernelInput>()
    private val images = LinkedHashMap<SourceKind, Any>()
    private val btfConversions = LinkedHashSet<BtfConversionKey>()
    private val symbolChildren = LinkedHashSet<SymbolChildKey>()
    private val childTerminals = LinkedHashMap<MaterialChildKey, MaterialChildTerminal>()
    private val ownedChildren = ArrayList<AutoCloseable>()
    private var reader: Any? = null
    private var checkpoint: Any? = null
    private var closed = false

    fun addInput(input: KernelInput) { inputs += input }
    fun inputs(): List<KernelInput> = inputs.toList()
    fun bind(reader: Any, checkpoint: Any) {
        check(this.reader == null && !closed)
        this.reader = reader
        this.checkpoint = checkpoint
    }
    fun reader(): Any = checkNotNull(reader) { "root is not open" }
    fun checkpoint(): Any = checkNotNull(checkpoint) { "root is not open" }

    fun prepareImage(kind: SourceKind): Any {
        check(!closed) { "root is closed" }
        images[kind]?.let { return it }
        val prepared = imagePreparer.prepare(reader(), kind, checkpoint(), scratchFaults)
        images[kind] = prepared.owner
        ownedChildren += prepared.owner as AutoCloseable
        recordTerminal(MaterialChildKey.Image(kind), MaterialChildTerminal(prepared.terminal,
            prepared.reason))
        return prepared.owner
    }

    fun beginBtfConversion(kind: SourceKind, target: BtfTarget): Boolean =
        btfConversions.add(BtfConversionKey(kind, target))

    fun beginSymbol(input: SymbolInput): Boolean = symbolChildren.add(SymbolChildKey(input))

    fun recordBtfTerminal(kind: SourceKind, target: BtfTarget,
        terminal: MaterialChildTerminal) {
        recordTerminal(MaterialChildKey.Btf(kind, target), terminal)
    }

    fun recordSymbolTerminal(input: SymbolInput, state: SourceState, reason: String) {
        recordTerminal(MaterialChildKey.Symbol(input),
            MaterialChildTerminal(state, reason))
    }

    fun terminal(key: MaterialChildKey): MaterialChildTerminal? = childTerminals[key]

    private fun recordTerminal(key: MaterialChildKey, terminal: MaterialChildTerminal) {
        check(!closed)
        childTerminals[key] = terminal
    }

    fun closeChildren() {
        if (closed) return
        closed = true
        var failure: Throwable? = null
        for (index in ownedChildren.indices.reversed()) try {
            ownedChildren[index].close()
        } catch (closeFailure: Throwable) {
            if (failure == null) failure = closeFailure else failure.addSuppressed(closeFailure)
        }
        ownedChildren.clear()
        images.clear()
        reader = null
        checkpoint = null
        if (failure != null) throw failure
    }

    private data class BtfConversionKey(val kind: SourceKind, val target: BtfTarget)
    private data class SymbolChildKey(val input: SymbolInput)
}

sealed interface MaterialChildKey {
    data class Image(val kind: SourceKind) : MaterialChildKey
    data class Btf(val kind: SourceKind, val target: BtfTarget) : MaterialChildKey
    data class Symbol(val child: SymbolInput) : MaterialChildKey
}

data class MaterialChildTerminal(val state: SourceState, val reason: String)

internal data class PreparedMaterial(val owner: Any, val terminal: SourceState, val reason: String)

internal fun interface ImagePreparer {
    fun prepare(reader: Any, kind: SourceKind, checkpoint: Any,
        faults: ScratchImageFaults): PreparedMaterial
}

/** Plans exact hidden nodes and owner-specific dependency edges before any source opens. */
internal object QueryPlanner {
    fun plan(caller: AnalysisRequest): io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph {
        val planned = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val hidden = LinkedHashMap<FactQuery<*>, FactQuery<*>>()
        val edges = ArrayList<io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph.ObjectDependencyEdge>()
        caller.queries().forEach { query -> planned.putIfAbsent(query, query) }
        caller.queries().forEach { query ->
            if (query is FactQuery.InitializedObject) {
                val layout = FactQuery.structLayout(query.scope(), query.typeName(), query.verification())
                val symbol = FactQuery.symbol(query.scope(), query.symbolName(),
                    AddressSpace.TEXT_RELATIVE, query.verification())
                for ((dependency, kind) in listOf(layout to FactKind.STRUCT_LAYOUT,
                    symbol to FactKind.SYMBOL_LOOKUP)) {
                    val retained = planned.putIfAbsent(dependency, dependency) ?: dependency
                    hidden.putIfAbsent(retained, retained)
                    edges += io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph.ObjectDependencyEdge(
                        io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph.ObjectDependencyEdgeKey(query, kind),
                        io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph.DependencyNodeKey(retained))
                }
            }
        }
        return io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph(
            caller, AnalysisRequest(ArrayList(planned.values)), caller.queries(),
            ArrayList(hidden.values), edges)
    }
}
