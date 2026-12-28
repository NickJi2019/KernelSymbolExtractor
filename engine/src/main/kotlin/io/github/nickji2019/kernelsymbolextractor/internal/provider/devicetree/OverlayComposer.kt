/*
 * Composes selected FDT overlays while tracking which source bytes and control properties
 * produced each result.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeLocation
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordAccess
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtSpan
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Applies already selected binary FDT overlays without mutating any parsed input. */
internal class OverlayComposer(private val checkpoint: OperationCheckpoint) {
    /**
     * Pairs a selected device-tree child and its source span with the parsed tree used as composer
     * input.
     */
    internal data class Input(
        val child: DeviceTreeChild,
        val span: FdtSpan,
        val tree: FdtParser.Tree
    )

    /** Identifies a property by its node path and property name. */
    internal data class PropertyKey(val path: String, val name: String)

    /**
     * Classifies whether a composed property is direct or was changed by one or both overlay fixup
     * types.
     */
    internal enum class Recipe {
        DIRECT,
        OVERLAY,
        OVERLAY_LOCAL_FIXUP,
        OVERLAY_EXTERNAL_FIXUP,
        OVERLAY_BOTH_FIXUPS
    }

    /**
     * Records a control property and its original coordinates and bytes when it influences an
     * overlay result.
     */
    internal data class ControlOrigin(
        val child: DeviceTreeChild,
        val path: String,
        val name: String,
        val viewOffset: Long,
        val rootOffset: Long,
        val length: Int,
        val bytes: ByteArray
    )

    /**
     * Records the composed property's source coordinates, transformation recipe, and control inputs
     * for evidence attribution.
     */
    internal data class PropertyOrigin(
        val child: DeviceTreeChild,
        val viewOffset: Long,
        val rootOffset: Long,
        val length: Int,
        val exactSourceBytes: Boolean,
        val recipe: Recipe,
        val controls: List<ControlOrigin>,
    )

    /** Records the source coordinates and control inputs for a composed node. */
    internal data class NodeOrigin(
        val child: DeviceTreeChild,
        val viewOffset: Long,
        val rootOffset: Long,
        val controls: List<ControlOrigin>
    )

    /** Returns the composed tree together with property and node origin maps. */
    internal data class Result(
        val tree: FdtParser.Tree,
        val origins: Map<PropertyKey, PropertyOrigin>,
        val nodeOrigins: Map<String, NodeOrigin>,
    )

    /**
     * Reports an overlay composition error, including whether the operation is unsupported and
     * which child caused it.
     */
    internal class Failure(
        val code: String,
        val unsupported: Boolean = false,
        val child: DeviceTreeChild? = null
    ) : RuntimeException(code)

    /** Holds a mutable property value while overlay operations update its bytes and provenance. */
    private data class PropertyValue(
        var bytes: ByteArray,
        val sourceBytes: ByteArray,
        val path: String,
        val name: String,
        var child: DeviceTreeChild,
        var viewOffset: Long,
        var rootOffset: Long,
        val sourceLength: Int,
        var recipe: Recipe,
        val controls: MutableList<ControlOrigin>,
    ) {
        /**
         * Copies the property bytes and control list so overlay edits do not mutate the earlier
         * tree state.
         */
        fun copyValue() = copy(bytes = bytes.copyOf(), controls = controls.toMutableList())
    }

    /** Represents a mutable node in the private tree used while applying overlay transactions. */
    private class Node(val name: String, val path: String, val origin: NodeOrigin?) {
        val properties = LinkedHashMap<String, PropertyValue>()
        val children = LinkedHashMap<String, Node>()
        val controls = origin?.controls?.toMutableList() ?: ArrayList()
    }

    /**
     * Maps an overlay fragment to its resolved base target, patch-relative node paths, and selector
     * evidence.
     */
    private data class ResolvedTarget(
        val path: String,
        val relativeNodes: Set<String>,
        val controls: List<ControlOrigin>
    )

    /**
     * Applies the ordered overlays to the base tree and returns an immutable result with
     * provenance.
     */
    fun apply(base: Input, overlays: List<Input>): Result {
        return freeze(compose(base, overlays))
    }

    /** Applies transactions and streams the current private tree without a final freeze copy. */
    fun applyAndScan(base: Input, overlays: List<Input>, emit: (DeviceTreeRecord) -> Unit) {
        visit(compose(base, overlays), base.child, emit)
    }

    /**
     * Builds the private mutable tree and applies each overlay to a copied candidate before
     * committing it.
     */
    private fun compose(base: Input, overlays: List<Input>): Node {
        if (overlays.isEmpty()) throw Failure("device_tree.overlay.empty")
        var current = fromTree(base)
        overlays.forEach { overlay ->
            checkpoint.check()
            val candidate = copyTree(current)
            try {
                applyOne(candidate, overlay)
            } catch (failure: Failure) {
                throw Failure(failure.code, failure.unsupported, overlay.child)
            }
            current = candidate
        }
        return current
    }

    /** Emits the current composed tree as device-tree records without first freezing a copy. */
    private fun visit(root: Node, baseChild: DeviceTreeChild, emit: (DeviceTreeRecord) -> Unit) {
        val pending = ArrayDeque<Pair<Node, Node?>>()
        pending.addLast(root to null)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (node, parent) = pending.removeLast()
            val origin = node.origin ?: throw Failure("device_tree.overlay.node_origin_missing")
            val nodeRecipe =
                if (origin.child === baseChild) "device_tree.direct"
                else "device_tree.overlay.overlay"
            emit(
                DeviceTreeRecord.Node(
                    node.path,
                    DeviceTreeLocation(
                        origin.child,
                        UInt64.fromBits(origin.viewOffset),
                        UInt64.fromBits(origin.rootOffset),
                        UInt64.fromBits(4),
                        StableCode(nodeRecipe))))
            for (property in node.properties.values) {
                checkpoint.check()
                val recipe =
                    when (property.recipe) {
                        Recipe.DIRECT -> "device_tree.direct"
                        Recipe.OVERLAY -> "device_tree.overlay.overlay"
                        Recipe.OVERLAY_LOCAL_FIXUP -> "device_tree.overlay.overlay_local_fixup"
                        Recipe.OVERLAY_EXTERNAL_FIXUP ->
                            "device_tree.overlay.overlay_external_fixup"
                        Recipe.OVERLAY_BOTH_FIXUPS -> "device_tree.overlay.overlay_both_fixups"
                    }
                val propertyLocation =
                    DeviceTreeLocation(
                        property.child,
                        UInt64.fromBits(property.viewOffset),
                        UInt64.fromBits(property.rootOffset),
                        UInt64.fromBits(property.sourceLength.toLong()),
                        StableCode(recipe))
                emit(
                    DeviceTreeRecord.PropertyBegin(
                        node.path,
                        property.name,
                        UInt64.fromBits(property.bytes.size.toLong()),
                        propertyLocation))
                var offset = 0
                while (offset < property.bytes.size) {
                    checkpoint.check()
                    val count = minOf(KernelResource.MAX_READ_BYTES, property.bytes.size - offset)
                    val chunk =
                        ModelSupport.copyBytes(
                            ByteBuffer.wrap(property.bytes, offset, count)
                                .slice()
                                .asReadOnlyBuffer())
                    emit(
                        DeviceTreeRecordAccess.property(
                            node.path, property.name, UInt64.fromBits(offset.toLong()), chunk))
                    offset += count
                }
                if (property.name == "reg" && property.bytes.isNotEmpty())
                    emitRegTuples(node, parent, property, propertyLocation, emit)
            }
            node.children.values.toList().asReversed().forEach { pending.addLast(it to node) }
        }
    }

    /**
     * Decodes `reg` property bytes into register-tuple records using the parent node's cell counts.
     */
    private fun emitRegTuples(
        node: Node,
        parent: Node?,
        property: PropertyValue,
        location: DeviceTreeLocation,
        emit: (DeviceTreeRecord) -> Unit
    ) {
        val addressProperty = parent?.properties?.get("#address-cells")
        val sizeProperty = parent?.properties?.get("#size-cells")
        val malformedAddress = addressProperty != null && addressProperty.bytes.size != 4
        val malformedSize = sizeProperty != null && sizeProperty.bytes.size != 4
        if (malformedAddress || malformedSize) {
            emit(
                DeviceTreeRecord.RegTupleUnavailable(
                    node.path, StableCode("fdt.cells.encoding"), location))
            return
        }
        val addressCells = addressProperty?.let { u32(it.bytes) } ?: 2L
        val sizeCells = sizeProperty?.let { u32(it.bytes) } ?: 1L
        val strideCells = addressCells + sizeCells
        if (strideCells == 0L) {
            emit(
                DeviceTreeRecord.RegTupleUnavailable(
                    node.path, StableCode("fdt.reg.zero_stride"), location))
            return
        }
        val stride = strideCells * 4L
        if (property.bytes.size.toLong() % stride != 0L) {
            emit(
                DeviceTreeRecord.RegTupleUnavailable(
                    node.path, StableCode("fdt.reg.tuple"), location))
            return
        }
        val count = property.bytes.size.toLong() / stride
        var tupleIndex = 0L
        while (tupleIndex < count) {
            checkpoint.check()
            val start = Math.multiplyExact(tupleIndex, stride).toInt()
            val tupleLocation =
                DeviceTreeLocation(
                    location.leaf(),
                    UInt64.fromBits(
                        Math.addExact(location.leafViewOffset().toBits(), start.toLong())),
                    UInt64.fromBits(Math.addExact(location.rootOffset().toBits(), start.toLong())),
                    UInt64.fromBits(stride),
                    location.recipeCode())
            emit(
                DeviceTreeRecord.RegTupleBegin(
                    node.path,
                    UInt64.fromBits(tupleIndex),
                    addressCells,
                    sizeCells,
                    UInt64.fromBits(stride),
                    tupleLocation))
            var tupleOffset = 0L
            while (tupleOffset < stride) {
                checkpoint.check()
                val length = minOf(KernelResource.MAX_READ_BYTES.toLong(), stride - tupleOffset).toInt()
                val chunk =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(property.bytes, start + tupleOffset.toInt(), length)
                            .slice()
                            .asReadOnlyBuffer())
                emit(
                    DeviceTreeRecordAccess.reg(
                        node.path,
                        UInt64.fromBits(tupleIndex),
                        UInt64.fromBits(tupleOffset),
                        chunk))
                tupleOffset += length
            }
            tupleIndex++
        }
    }

    /**
     * Builds a mutable node tree from parsed FDT nodes and properties while assigning source
     * origins.
     */
    private fun fromTree(input: Input): Node {
        val nodes = LinkedHashMap<String, Node>()
        input.tree.nodes.forEach { item ->
            checkpoint.check()
            val path = item.path
            val name = if (path == "/") "" else path.substringAfterLast('/')
            val node =
                Node(
                    name,
                    path,
                    NodeOrigin(
                        input.child,
                        item.offset,
                        checkedAdd(input.span.offset, item.offset),
                        emptyList()))
            if (nodes.put(path, node) != null)
                throw Failure("device_tree.overlay.tree_duplicate_node")
        }
        if (nodes["/"] == null) throw Failure("device_tree.overlay.tree_root_missing")
        nodes.values.forEach { node ->
            if (node.path == "/") return@forEach
            val parentPath = parent(node.path)
            val parentNode =
                nodes[parentPath] ?: throw Failure("device_tree.overlay.tree_parent_missing")
            if (parentNode.children.put(node.name, node) != null)
                throw Failure("device_tree.overlay.tree_duplicate_child")
        }
        input.tree.properties.forEach { property ->
            checkpoint.check()
            val node =
                nodes[property.path]
                    ?: throw Failure("device_tree.overlay.tree_property_node_missing")
            node.properties[property.name] =
                PropertyValue(
                    property.bytes.copyOf(),
                    property.bytes,
                    property.path,
                    property.name,
                    input.child,
                    property.offset,
                    checkedAdd(input.span.offset, property.offset),
                    property.bytes.size,
                    Recipe.DIRECT,
                    ArrayList())
        }
        return nodes.getValue("/")
    }

    /**
     * Applies one overlay by resolving fragments, adjusting phandles, applying fixups, merging
     * patches, and updating symbols.
     */
    private fun applyOne(base: Node, input: Input) {
        val overlay = fromTree(input)
        val basePaths = indexNodes(base)
        val basePhandles = phandles(base)
        val maxBasePhandle = basePhandles.maxByOrNull { it.key }
        val delta = phandleDelta(maxBasePhandle?.key ?: 0L)
        val deltaControls = maxBasePhandle?.value?.let(::phandleControls).orEmpty()
        adjustOverlayPhandles(overlay, delta, deltaControls)
        adjustLocalPhandles(overlay, delta, deltaControls)
        applyExternalFixups(base, overlay)
        val overlayPhandles = phandles(overlay)
        if (overlayPhandles.keys.any(basePhandles::containsKey))
            throw Failure("device_tree.overlay.phandle_collision")

        val fragments = overlay.children.values.filter { it.children.containsKey("__overlay__") }
        if (fragments.isEmpty()) throw Failure("device_tree.overlay.fragment_missing")
        val resolvedTargets = LinkedHashMap<String, ResolvedTarget>()
        val pendingMerges = ArrayList<Triple<Node, Node, List<ControlOrigin>>>()
        for (fragment in fragments) {
            checkpoint.check()
            val targetPathProperty = fragment.properties["target-path"]
            val targetPhandleProperty = fragment.properties["target"]
            if (targetPathProperty != null && targetPhandleProperty != null)
                throw Failure("device_tree.overlay.dual_target_selector", unsupported = true)
            if (targetPathProperty == null && targetPhandleProperty == null)
                throw Failure("device_tree.overlay.target_missing")
            val target =
                if (targetPathProperty != null) {
                    val path =
                        oneString(targetPathProperty.bytes, "device_tree.overlay.target_path")
                    basePaths[path] ?: throw Failure("device_tree.overlay.target_path_missing")
                } else {
                    val phandle =
                        oneCell(targetPhandleProperty!!.bytes, "device_tree.overlay.target_phandle")
                    basePhandles[phandle]
                        ?: throw Failure("device_tree.overlay.target_phandle_missing")
                }
            val selector = targetPathProperty ?: targetPhandleProperty!!
            val targetControls = ArrayList<ControlOrigin>()
            addControl(targetControls, controlOf(selector))
            selector.controls.forEach { addControl(targetControls, it) }
            if (targetPhandleProperty != null)
                phandleControls(target).forEach { addControl(targetControls, it) }
            val patch =
                fragment.children["__overlay__"]
                    ?: throw Failure("device_tree.overlay.payload_missing")
            preventPhandleOverwrite(target, patch, overlay)
            resolvedTargets[fragment.name] =
                ResolvedTarget(target.path, relativeNodePaths(patch), targetControls)
            pendingMerges.add(Triple(target, patch, targetControls))
        }
        pendingMerges.forEach { (target, patch, controls) ->
            checkpoint.check()
            merge(target, patch, controls)
        }
        updateSymbols(base, overlay, resolvedTargets)
    }

    /**
     * Applies `__local_fixups__` offsets to overlay property phandles and records their control
     * inputs.
     */
    private fun adjustLocalPhandles(
        overlay: Node,
        delta: Long,
        deltaControls: List<ControlOrigin>
    ) {
        val fixups = overlay.children["__local_fixups__"] ?: return
        val pending = ArrayDeque<Pair<Node, Node>>()
        pending.addLast(overlay to fixups)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (target, fixup) = pending.removeLast()
            fixup.properties.forEach { (propertyName, encodedOffsets) ->
                checkpoint.check()
                val property =
                    target.properties[propertyName]
                        ?: throw Failure("device_tree.overlay.local_fixup_property_missing")
                if (encodedOffsets.bytes.isEmpty() || encodedOffsets.bytes.size % 4 != 0)
                    throw Failure("device_tree.overlay.local_fixup_offsets")
                var index = 0
                while (index < encodedOffsets.bytes.size) {
                    checkpoint.check()
                    val offset = u32(encodedOffsets.bytes, index)
                    if (offset > property.bytes.size.toLong() - 4L)
                        throw Failure("device_tree.overlay.local_fixup_offset_range")
                    val old = u32(property.bytes, offset.toInt())
                    if (old == 0L || old > MAX_PHANDLE || old + delta > MAX_PHANDLE)
                        throw Failure("device_tree.overlay.local_fixup_phandle_range")
                    putU32(property.bytes, offset.toInt(), old + delta)
                    property.recipe = combine(property.recipe, Recipe.OVERLAY_LOCAL_FIXUP)
                    addControl(property.controls, controlOf(encodedOffsets))
                    deltaControls.forEach { addControl(property.controls, it) }
                    index += 4
                }
            }
            fixup.children.forEach { (name, childFixup) ->
                val child =
                    target.children[name]
                        ?: throw Failure("device_tree.overlay.local_fixup_node_missing")
                pending.addLast(child to childFixup)
            }
        }
    }

    /**
     * Resolves `__fixups__` labels through base symbols and writes the matching base phandles into
     * overlay references.
     */
    private fun applyExternalFixups(base: Node, overlay: Node) {
        val fixups = overlay.children["__fixups__"] ?: return
        if (fixups.properties.isEmpty()) return
        val baseSymbols =
            base.children["__symbols__"]
                ?: throw Failure("device_tree.overlay.base_symbols_missing")
        val basePhandles = phandles(base)
        val overlayNodes = indexNodes(overlay)
        val baseNodes = indexNodes(base)
        fixups.properties.forEach { (label, references) ->
            checkpoint.check()
            val symbol =
                baseSymbols.properties[label] ?: throw Failure("device_tree.overlay.symbol_missing")
            val symbolPath = oneString(symbol.bytes, "device_tree.overlay.symbol_path")
            val symbolNode =
                baseNodes[symbolPath] ?: throw Failure("device_tree.overlay.symbol_target_missing")
            val phandle =
                phandleAt(symbolNode) ?: throw Failure("device_tree.overlay.symbol_phandle_missing")
            val strings =
                nulStrings(references.bytes, "device_tree.overlay.external_fixup_encoding")
            strings.forEach { reference ->
                checkpoint.check()
                val first = reference.indexOf(':')
                val second = if (first >= 0) reference.indexOf(':', first + 1) else -1
                if (first <= 0 || second <= first + 1 || second == reference.lastIndex)
                    throw Failure("device_tree.overlay.external_fixup_syntax")
                val path = reference.substring(0, first)
                val propertyName = reference.substring(first + 1, second)
                val offset =
                    reference.substring(second + 1).toLongOrNull()
                        ?: throw Failure("device_tree.overlay.external_fixup_offset")
                val node =
                    overlayNodes[path]
                        ?: throw Failure("device_tree.overlay.external_fixup_node_missing")
                val property =
                    node.properties[propertyName]
                        ?: throw Failure("device_tree.overlay.external_fixup_property_missing")
                if (offset < 0 || offset > property.bytes.size.toLong() - 4L)
                    throw Failure("device_tree.overlay.external_fixup_offset_range")
                putU32(property.bytes, offset.toInt(), phandle)
                property.recipe = combine(property.recipe, Recipe.OVERLAY_EXTERNAL_FIXUP)
                addControl(property.controls, controlOf(references))
                addControl(property.controls, controlOf(symbol))
                symbol.controls.forEach { addControl(property.controls, it) }
                phandleControls(symbolNode).forEach { addControl(property.controls, it) }
            }
        }
        // Rebuild the base map to keep the same validation contract for every reference.
        if (basePhandles.isEmpty() && fixups.properties.isNotEmpty())
            throw Failure("device_tree.overlay.base_phandle_missing")
    }

    /**
     * Translates overlay symbol paths through their fragment targets and adds the resulting labels
     * to the base symbol node.
     */
    private fun updateSymbols(
        base: Node,
        overlay: Node,
        resolvedTargets: Map<String, ResolvedTarget>
    ) {
        val symbols = overlay.children["__symbols__"] ?: return
        var targetSymbols = base.children["__symbols__"]
        if (targetSymbols == null) {
            val origin =
                symbols.origin ?: throw Failure("device_tree.overlay.symbol_origin_missing")
            targetSymbols =
                Node(
                    "__symbols__",
                    childPath("/", "__symbols__"),
                    origin.copy(controls = mergeControls(symbols.controls, origin.controls)))
            base.children[targetSymbols.name] = targetSymbols
        }
        symbols.properties.forEach { (label, value) ->
            checkpoint.check()
            val overlayPath = oneString(value.bytes, "device_tree.overlay.overlay_symbol_path")
            val first = overlayPath.indexOf('/', 1)
            if (!overlayPath.startsWith("/") || first < 0)
                throw Failure("device_tree.overlay.overlay_symbol_path")
            val fragmentName = overlayPath.substring(1, first)
            val target =
                resolvedTargets[fragmentName]
                    ?: throw Failure("device_tree.overlay.symbol_fragment_missing")
            val marker = "/__overlay__"
            val markerAt = overlayPath.indexOf(marker, first)
            if (markerAt != first ||
                (overlayPath.length > markerAt + marker.length &&
                    overlayPath[markerAt + marker.length] != '/'))
                throw Failure("device_tree.overlay.overlay_symbol_path")
            val suffix = overlayPath.substring(markerAt + marker.length)
            val relative =
                when {
                    suffix.isEmpty() -> ""
                    suffix.startsWith('/') && suffix.length > 1 -> suffix.substring(1)
                    else -> throw Failure("device_tree.overlay.overlay_symbol_path")
                }
            if (!isCanonicalRelativePath(relative) || relative !in target.relativeNodes)
                throw Failure("device_tree.overlay.overlay_symbol_path")
            val translated =
                if (relative.isEmpty()) target.path else joinPath(target.path, relative)
            if (!indexNodes(base).containsKey(translated))
                throw Failure("device_tree.overlay.symbol_target_missing")
            val origin = value.copyValue()
            target.controls.forEach { addControl(origin.controls, it) }
            val translatedBytes = (translated + "\u0000").toByteArray(StandardCharsets.UTF_8)
            val existing = targetSymbols.properties[label]
            if (existing != null) {
                if (!existing.bytes.contentEquals(translatedBytes))
                    throw Failure("device_tree.overlay.symbol_conflict")
                return@forEach
            }
            origin.bytes = translatedBytes
            // Symbol paths are derived from the overlay fragment/target pair, not a source property
            // byte range.
            origin.recipe = Recipe.OVERLAY
            targetSymbols.properties[label] = origin
        }
    }

    /** Copies overlay properties onto a target node and recursively merges matching children. */
    private fun merge(target: Node, patch: Node, controls: List<ControlOrigin>) {
        val pending = ArrayDeque<Triple<Node, Node, List<ControlOrigin>>>()
        pending.addLast(Triple(target, patch, controls))
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (destination, source, fragmentControls) = pending.removeLast()
            source.properties.forEach { (name, value) ->
                val copied = value.copyValue()
                if (copied.recipe == Recipe.DIRECT) copied.recipe = Recipe.OVERLAY
                fragmentControls.forEach { addControl(copied.controls, it) }
                destination.properties[name] = copied
            }
            source.children.forEach { (name, sourceChild) ->
                checkpoint.check()
                val existing = destination.children[name]
                if (existing == null)
                    destination.children[name] =
                        rebase(sourceChild, destination.path, fragmentControls)
                else pending.addLast(Triple(existing, sourceChild, fragmentControls))
            }
        }
    }

    /**
     * libfdt keeps an existing base phandle when an overlay writes a phandle onto the same node.
     * References to that overlay-local phandle are rewritten through the matching __local_fixups__
     * entry before the node is merged.
     */
    private fun preventPhandleOverwrite(baseTarget: Node, patch: Node, overlay: Node) {
        val overlayNodes = indexNodes(overlay)
        val fixupsByTarget = LinkedHashMap<String, Node>()
        overlay.children["__local_fixups__"]?.let { fixupRoot ->
            indexNodes(fixupRoot).values.forEach { fixup ->
                val targetPath =
                    if (fixup.path == "/__local_fixups__") "/"
                    else fixup.path.removePrefix("/__local_fixups__")
                fixupsByTarget[targetPath] = fixup
            }
        }
        val pending = ArrayDeque<Pair<Node, Node>>()
        pending.addLast(baseTarget to patch)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (baseNode, overlayNode) = pending.removeLast()
            val basePhandle = phandleAt(baseNode)
            val overlayPhandle = phandleAt(overlayNode)
            if (basePhandle != null && overlayPhandle != null) {
                val phandleControls = phandleControls(baseNode)
                for (name in listOf("phandle", "linux,phandle")) {
                    val property = overlayNode.properties[name] ?: continue
                    putU32(property.bytes, 0, basePhandle)
                    property.recipe = combine(property.recipe, Recipe.OVERLAY_LOCAL_FIXUP)
                    phandleControls.forEach { addControl(property.controls, it) }
                }
                rewriteLocalReferences(
                    overlayPhandle, basePhandle, phandleControls, fixupsByTarget, overlayNodes)
            }
            overlayNode.children.forEach { (name, child) ->
                val baseChild = baseNode.children[name] ?: return@forEach
                pending.addLast(baseChild to child)
            }
        }
    }

    /**
     * Rewrites local references from an overwritten overlay phandle to the base node's retained
     * phandle.
     */
    private fun rewriteLocalReferences(
        oldPhandle: Long,
        newPhandle: Long,
        phandleControls: List<ControlOrigin>,
        fixupsByTarget: Map<String, Node>,
        overlayNodes: Map<String, Node>
    ) {
        fixupsByTarget.forEach { (targetPath, fixupNode) ->
            checkpoint.check()
            val target =
                overlayNodes[targetPath]
                    ?: throw Failure("device_tree.overlay.local_fixup_node_missing")
            fixupNode.properties.forEach { (propertyName, encodedOffsets) ->
                checkpoint.check()
                val property =
                    target.properties[propertyName]
                        ?: throw Failure("device_tree.overlay.local_fixup_property_missing")
                if (encodedOffsets.bytes.isEmpty() || encodedOffsets.bytes.size % 4 != 0)
                    throw Failure("device_tree.overlay.local_fixup_offsets")
                var index = 0
                while (index < encodedOffsets.bytes.size) {
                    checkpoint.check()
                    val offset = u32(encodedOffsets.bytes, index)
                    if (offset > property.bytes.size.toLong() - 4L)
                        throw Failure("device_tree.overlay.local_fixup_offset_range")
                    if (u32(property.bytes, offset.toInt()) == oldPhandle) {
                        putU32(property.bytes, offset.toInt(), newPhandle)
                        property.recipe = combine(property.recipe, Recipe.OVERLAY_LOCAL_FIXUP)
                        addControl(property.controls, controlOf(encodedOffsets))
                        phandleControls.forEach { addControl(property.controls, it) }
                    }
                    index += 4
                }
            }
        }
    }

    /**
     * Copies an overlay subtree beneath a new parent path while preserving and extending origin
     * controls.
     */
    private fun rebase(node: Node, parentPath: String, controls: List<ControlOrigin>): Node {
        val origin = node.origin?.copy(controls = mergeControls(node.controls, controls))
        val root = Node(node.name, childPath(parentPath, node.name), origin)
        val pending = ArrayDeque<Pair<Node, Node>>()
        pending.addLast(node to root)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (source, target) = pending.removeLast()
            source.controls.forEach { addControl(target.controls, it) }
            controls.forEach { addControl(target.controls, it) }
            source.properties.forEach { (name, value) ->
                val copied = value.copyValue()
                if (copied.recipe == Recipe.DIRECT) copied.recipe = Recipe.OVERLAY
                controls.forEach { addControl(copied.controls, it) }
                target.properties[name] = copied
            }
            source.children.forEach { (name, child) ->
                val childOrigin =
                    child.origin?.copy(controls = mergeControls(child.controls, controls))
                val copied = Node(name, childPath(target.path, name), childOrigin)
                target.children[name] = copied
                pending.addLast(child to copied)
            }
        }
        return root
    }

    /** Freezes the mutable tree into parser nodes, properties, and source-origin maps. */
    private fun freeze(root: Node): Result {
        val nodes = ArrayList<FdtParser.Node>()
        val properties = ArrayList<FdtParser.Property>()
        val origins = LinkedHashMap<PropertyKey, PropertyOrigin>()
        val nodeOrigins = LinkedHashMap<String, NodeOrigin>()
        val pending = ArrayDeque<Node>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val node = pending.removeLast()
            nodes.add(
                FdtParser.Node(
                    node.path,
                    node.origin?.viewOffset
                        ?: node.properties.values.firstOrNull()?.viewOffset
                        ?: 0L))
            node.origin?.let { nodeOrigins[node.path] = it.copy(controls = node.controls.toList()) }
            node.properties.forEach { (name, property) ->
                checkpoint.check()
                val bytes = property.bytes.copyOf()
                properties.add(FdtParser.Property(node.path, name, bytes, property.viewOffset))
                origins[PropertyKey(node.path, name)] =
                    PropertyOrigin(
                        property.child,
                        property.viewOffset,
                        property.rootOffset,
                        property.sourceLength,
                        bytes.size == property.sourceBytes.size &&
                            bytes.contentEquals(property.sourceBytes),
                        property.recipe,
                        property.controls.toList())
            }
            node.children.values.toList().asReversed().forEach(pending::addLast)
        }
        return Result(
            FdtParser.Tree(properties.toList(), nodes.toList(), 0L),
            origins.toMap(),
            nodeOrigins.toMap())
    }

    /** Indexes all nodes in a mutable tree by their absolute paths. */
    private fun indexNodes(root: Node): Map<String, Node> {
        val indexed = LinkedHashMap<String, Node>()
        val pending = ArrayDeque<Node>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val node = pending.removeLast()
            indexed[node.path] = node
            node.children.values.forEach(pending::addLast)
        }
        return indexed
    }

    /**
     * Returns node paths relative to a subtree root, including the empty path for the root itself.
     */
    private fun relativeNodePaths(root: Node): Set<String> {
        val paths = LinkedHashSet<String>()
        val prefix = if (root.path == "/") "/" else root.path + "/"
        val pending = ArrayDeque<Node>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val node = pending.removeLast()
            paths.add(if (node === root) "" else node.path.removePrefix(prefix))
            node.children.values.forEach(pending::addLast)
        }
        return paths
    }

    /**
     * Checks that a relative node path has no empty, current-directory, or parent-directory
     * segments.
     */
    private fun isCanonicalRelativePath(path: String): Boolean =
        path.isEmpty() || path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }

    /** Builds a map from each unique phandle to its node and rejects duplicate phandles. */
    private fun phandles(root: Node): Map<Long, Node> {
        val result = LinkedHashMap<Long, Node>()
        indexNodes(root).values.forEach { node ->
            checkpoint.check()
            val value = phandleAt(node) ?: return@forEach
            if (result.put(value, node) != null)
                throw Failure("device_tree.overlay.phandle_duplicate")
        }
        return result
    }

    /**
     * Reads and validates a node's `phandle` and `linux,phandle` properties, rejecting mismatched
     * aliases.
     */
    private fun phandleAt(node: Node): Long? {
        val first = node.properties["phandle"]
        val second = node.properties["linux,phandle"]
        if (first == null && second == null) return null
        val value = first?.let { oneCell(it.bytes, "device_tree.overlay.phandle_encoding") }
        val alias = second?.let { oneCell(it.bytes, "device_tree.overlay.phandle_encoding") }
        if (value != null && alias != null && value != alias)
            throw Failure("device_tree.overlay.phandle_mismatch")
        return (value ?: alias!!).also {
            if (it == 0L || it > MAX_PHANDLE) throw Failure("device_tree.overlay.phandle_range")
        }
    }

    /** Uses the maximum existing base phandle as the offset applied to overlay-local phandles. */
    private fun phandleDelta(maximum: Long): Long = maximum

    /** Adds the base phandle offset to each overlay node's phandle properties. */
    private fun adjustOverlayPhandles(root: Node, delta: Long, deltaControls: List<ControlOrigin>) {
        val pending = ArrayDeque<Node>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val node = pending.removeLast()
            for (name in listOf("phandle", "linux,phandle")) {
                val property = node.properties[name] ?: continue
                val old = oneCell(property.bytes, "device_tree.overlay.phandle_encoding")
                if (old + delta > MAX_PHANDLE)
                    throw Failure("device_tree.overlay.phandle_exhausted")
                putU32(property.bytes, 0, old + delta)
                if (delta != 0L) {
                    property.recipe = combine(property.recipe, Recipe.OVERLAY_LOCAL_FIXUP)
                    deltaControls.forEach { addControl(property.controls, it) }
                }
            }
            node.children.values.forEach(pending::addLast)
        }
    }

    /** Collects the source controls that establish a node's phandle value. */
    private fun phandleControls(node: Node): List<ControlOrigin> {
        val controls = ArrayList<ControlOrigin>()
        for (name in listOf("phandle", "linux,phandle")) {
            val property = node.properties[name] ?: continue
            addControl(controls, controlOf(property))
            property.controls.forEach { addControl(controls, it) }
        }
        return controls
    }

    /** Creates a control-origin record from a property's original bytes and source coordinates. */
    private fun controlOf(property: PropertyValue) =
        ControlOrigin(
            property.child,
            property.path,
            property.name,
            property.viewOffset,
            property.rootOffset,
            property.sourceLength,
            property.sourceBytes.copyOf())

    /** Adds a control origin unless the same child, path, and property name is already recorded. */
    private fun addControl(controls: MutableList<ControlOrigin>, control: ControlOrigin) {
        if (controls.none {
            it.child === control.child && it.path == control.path && it.name == control.name
        })
            controls.add(control)
    }

    /**
     * Combines control origins while removing duplicates by source identity and property
     * coordinates.
     */
    private fun mergeControls(
        first: List<ControlOrigin>,
        second: List<ControlOrigin>
    ): List<ControlOrigin> {
        val merged = ArrayList<ControlOrigin>(first.size + second.size)
        first.forEach { addControl(merged, it) }
        second.forEach { addControl(merged, it) }
        return merged
    }

    /** Splits a NUL-terminated string list and rejects empty or malformed entries. */
    private fun nulStrings(bytes: ByteArray, reason: String): List<String> {
        if (bytes.isEmpty() || bytes.last() != 0.toByte()) throw Failure(reason)
        val values = ArrayList<String>()
        var start = 0
        bytes.indices
            .filter { bytes[it] == 0.toByte() }
            .forEach { end ->
                if (end == start) throw Failure(reason)
                values.add(decode(bytes.copyOfRange(start, end), reason))
                start = end + 1
            }
        return values
    }

    /** Reads one NUL-terminated absolute path from a property value. */
    private fun oneString(bytes: ByteArray, reason: String): String {
        val list = nulStrings(bytes, reason)
        if (list.size != 1 || !list.single().startsWith("/")) throw Failure(reason)
        return list.single()
    }

    /** Decodes UTF-8 with malformed and unmappable input rejected as an overlay failure. */
    private fun decode(bytes: ByteArray, reason: String): String =
        try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            throw Failure(reason)
        }

    /** Reads a property value containing exactly one valid 32-bit phandle cell. */
    private fun oneCell(bytes: ByteArray, reason: String): Long {
        if (bytes.size != 4) throw Failure(reason)
        return u32(bytes, 0).also { if (it == 0L || it > MAX_PHANDLE) throw Failure(reason) }
    }

    /** Reads one unsigned 32-bit big-endian cell from a byte array at the given offset. */
    private fun u32(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL

    /** Reads one unsigned 32-bit big-endian cell from a four-byte array. */
    private fun u32(bytes: ByteArray): Long =
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL

    /** Writes a 32-bit big-endian cell into the supplied byte array. */
    private fun putU32(bytes: ByteArray, offset: Int, value: Long) {
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).putInt(value.toInt())
    }

    /**
     * Combines transformation recipes and records when both local and external fixups affected a
     * property.
     */
    private fun combine(current: Recipe, added: Recipe): Recipe =
        when {
            current == Recipe.OVERLAY_LOCAL_FIXUP && added == Recipe.OVERLAY_EXTERNAL_FIXUP ||
                current == Recipe.OVERLAY_EXTERNAL_FIXUP && added == Recipe.OVERLAY_LOCAL_FIXUP ->
                Recipe.OVERLAY_BOTH_FIXUPS

            current == Recipe.OVERLAY_LOCAL_FIXUP || added == Recipe.OVERLAY_LOCAL_FIXUP ->
                Recipe.OVERLAY_LOCAL_FIXUP
            current == Recipe.OVERLAY_EXTERNAL_FIXUP || added == Recipe.OVERLAY_EXTERNAL_FIXUP ->
                Recipe.OVERLAY_EXTERNAL_FIXUP
            else -> Recipe.OVERLAY
        }

    /** Returns the parent path of an absolute node path, using `/` for top-level nodes. */
    private fun parent(path: String): String =
        if (path.lastIndexOf('/') <= 0) "/" else path.substringBeforeLast('/')

    /** Builds a child node's absolute path beneath its parent. */
    private fun childPath(parent: String, child: String): String =
        if (parent == "/") "/$child" else "$parent/$child"

    /** Joins an absolute parent path with a relative descendant path. */
    private fun joinPath(parent: String, suffix: String): String =
        if (parent == "/") "/$suffix" else "$parent/$suffix"

    /** Deep-copies a mutable tree, including property bytes and control lists. */
    private fun copyTree(root: Node): Node {
        val copyRoot = Node(root.name, root.path, root.origin)
        val pending = ArrayDeque<Pair<Node, Node>>()
        pending.addLast(root to copyRoot)
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val (source, target) = pending.removeLast()
            source.controls.forEach { addControl(target.controls, it) }
            source.properties.forEach { (name, value) ->
                target.properties[name] = value.copyValue()
            }
            source.children.forEach { (name, child) ->
                val copied = Node(child.name, child.path, child.origin)
                target.children[name] = copied
                pending.addLast(child to copied)
            }
        }
        return copyRoot
    }

    /** Adds nonnegative source offsets while rejecting signed overflow. */
    private fun checkedAdd(left: Long, right: Long): Long {
        if (left < 0 || right < 0 || left > Long.MAX_VALUE - right)
            throw Failure("device_tree.overlay.offset_overflow")
        return left + right
    }

    companion object {
        private const val MAX_PHANDLE = 0xffff_fffeL
    }
}
