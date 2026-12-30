/*
 * Exercises overlay composition, fixups, phandle relocation, immutability, and ordering through
 * parsed FDT fixtures.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtSpan
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks composition of parsed device-tree overlays into an immutable result. */
internal class OverlayComposerTest {
    /** Describes a device-tree node fixture by name and property bytes. */
    private data class NodeSpec(
        val name: String,
        val properties: Map<String, ByteArray> = emptyMap(),
        val children: List<NodeSpec> = emptyList(),
    )

    /** Encodes a string as a NUL-terminated device-tree property value. */
    private fun text(value: String) = (value + "\u0000").toByteArray()

    /** Encodes one integer cell in device-tree byte order. */
    private fun cell(value: Long) =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value.toInt()).array()

    /** Encodes integer cells in device-tree byte order. */
    private fun cells(vararg values: Long) =
        ByteBuffer.allocate(values.size * 4)
            .order(ByteOrder.BIG_ENDIAN)
            .also { buffer -> values.forEach { buffer.putInt(it.toInt()) } }
            .array()

    /** Serializes a node specification into an FDT fixture. */
    private fun image(root: NodeSpec): ByteArray {
        val stringOffsets = LinkedHashMap<String, Int>()

        // Insert stable string offsets in first-use order.
        /** Adds property names from the node specification to the fixture string table. */
        fun addNames(node: NodeSpec) {
            node.properties.keys.forEach { name ->
                if (name !in stringOffsets) stringOffsets[name] = 0
            }
            node.children.forEach(::addNames)
        }
        stringOffsets.clear()
        addNames(root)
        var stringOffset = 0
        val strings = ByteArrayOutputStream()
        stringOffsets.keys.toList().forEach { name ->
            stringOffsets[name] = stringOffset
            val bytes = (name + "\u0000").toByteArray()
            strings.write(bytes)
            stringOffset += bytes.size
        }
        val structure = ByteArrayOutputStream()
        /** Writes one FDT word to the fixture buffer. */
        fun putWord(value: Int) {
            structure.write(
                ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array())
        }

        /** Pads the FDT fixture buffer to its required alignment. */
        fun align() {
            while (structure.size() % 4 != 0) structure.write(0)
        }

        /** Serializes a node and its properties into the fixture structure block. */
        fun emit(node: NodeSpec) {
            putWord(1)
            structure.write(node.name.toByteArray())
            structure.write(0)
            align()
            node.properties.forEach { (name, bytes) ->
                putWord(3)
                putWord(bytes.size)
                putWord(stringOffsets.getValue(name))
                structure.write(bytes)
                align()
            }
            node.children.forEach(::emit)
            putWord(2)
        }
        emit(root)
        putWord(9)
        val structOffset = 56
        val stringsOffset = structOffset + structure.size()
        val total = stringsOffset + strings.size()
        return ByteBuffer.allocate(total)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(0xd00dfeed.toInt())
            .putInt(total)
            .putInt(structOffset)
            .putInt(stringsOffset)
            .putInt(40)
            .putInt(17)
            .putInt(16)
            .putInt(0)
            .putInt(strings.size())
            .putInt(structure.size())
            .putLong(0)
            .putLong(0)
            .put(structure.toByteArray())
            .put(strings.toByteArray())
            .array()
    }

    /** Creates a bounded reader over fixture bytes. */
    private fun reader(bytes: ByteArray): BoundedReader =
        object : BoundedReader {
            override val size = bytes.size.toLong()

            /** Returns the requested fixture byte range or reports the configured source fault. */
            override fun readFully(offset: Long, length: Int): ByteBuffer =
                ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
        }

    /** Parses fixture bytes into an FDT tree for composition tests. */
    private fun tree(bytes: ByteArray) = FdtParser(reader(bytes), OperationCheckpoint()).parse()

    /** Creates an artifact input over fixture bytes with the given source index and root offset. */
    private fun input(index: Int, bytes: ByteArray, spanOffset: Long = 0): OverlayComposer.Input {
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())

                /** Closes the fixture source. */
                override fun close() = Unit
            }
        }
        val child = DeviceTreeChild(TestSources.inputRawFdt(source), index)
        return OverlayComposer.Input(
            child, FdtSpan(spanOffset, bytes.size.toLong(), index), tree(bytes))
    }

    /** Wraps a parsed FDT tree as an overlay-composer input. */
    private fun input(index: Int, tree: FdtParser.Tree): OverlayComposer.Input {
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = 40L

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(ByteBuffer.wrap(ByteArray(length)).asReadOnlyBuffer())

                /** Closes the fixture source. */
                override fun close() = Unit
            }
        }
        return OverlayComposer.Input(
            DeviceTreeChild(TestSources.inputRawFdt(source), index), FdtSpan(0, 40, index), tree)
    }

    /** Creates an overlay composer configured for these tests. */
    private fun composer() = OverlayComposer(OperationCheckpoint())

    /** Returns the single named property at a path in a composition result. */
    private fun prop(result: OverlayComposer.Result, path: String, name: String) =
        result.tree.properties.single { it.path == path && it.name == name }

    /** Returns the single named property at a path in a parsed tree. */
    private fun prop(tree: FdtParser.Tree, path: String, name: String) =
        tree.properties.single { it.path == path && it.name == name }

    /** Verifies that target path overwrites and adds properties and children in order. */
    @Test
    fun targetPathOverwritesAndAddsPropertiesAndChildrenInOrder() {
        val baseBytes =
            image(NodeSpec("", children = listOf(NodeSpec("soc", mapOf("status" to text("okay"))))))
        val firstBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/soc")),
                                listOf(
                                    NodeSpec(
                                        "__overlay__",
                                        mapOf("status" to text("disabled")),
                                        listOf(NodeSpec("device", mapOf("value" to cell(1))))))))))
        val secondBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/soc")),
                                listOf(
                                    NodeSpec(
                                        "__overlay__",
                                        mapOf("status" to text("enabled")),
                                        listOf(NodeSpec("device", mapOf("value" to cell(2))))))))))
        val base = input(0, baseBytes)
        val first = input(1, firstBytes, 100)
        val second = input(2, secondBytes, 200)

        val result = composer().apply(base, listOf(first, second))

        assertArrayEquals(text("enabled"), prop(result, "/soc", "status").bytes)
        assertArrayEquals(cell(2), prop(result, "/soc/device", "value").bytes)
        val origin = result.origins.getValue(OverlayComposer.PropertyKey("/soc", "status"))
        assertEquals(second.child, origin.child)
        assertEquals(
            200L + prop(second.tree, "/fragment@0/__overlay__", "status").offset, origin.rootOffset)
        assertEquals(OverlayComposer.Recipe.OVERLAY, origin.recipe)
        assertTrue(origin.exactSourceBytes)
        assertEquals(
            OverlayComposer.Recipe.OVERLAY,
            result.origins.getValue(OverlayComposer.PropertyKey("/soc/device", "value")).recipe)
        assertEquals(base.child, result.nodeOrigins.getValue("/soc").child)
        assertEquals(first.child, result.nodeOrigins.getValue("/soc/device").child)
        assertArrayEquals(text("okay"), prop(base.tree, "/soc", "status").bytes)
    }

    /** Verifies that dual target is unsupported and caller inputs stay untouched. */
    @Test
    fun dualTargetIsUnsupportedAndCallerInputsStayUntouched() {
        val base = input(0, image(NodeSpec("", children = listOf(NodeSpec("soc")))))
        val overlayBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/soc"), "target" to cell(1)),
                                listOf(NodeSpec("__overlay__", mapOf("x" to cell(7))))))))
        val overlay = input(1, overlayBytes)
        val before = prop(overlay.tree, "/fragment@0", "target").bytes.copyOf()

        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(overlay))
            }

        assertEquals("device_tree.overlay.dual_target_selector", error.code)
        assertTrue(error.unsupported)
        assertArrayEquals(before, prop(overlay.tree, "/fragment@0", "target").bytes)
    }

    /** Verifies that phandle target and local reference are relocated without mutating input. */
    @Test
    fun phandleTargetAndLocalReferenceAreRelocatedWithoutMutatingInput() {
        val base =
            input(
                0,
                image(
                    NodeSpec("", children = listOf(NodeSpec("soc", mapOf("phandle" to cell(5)))))))
        val localReference = byteArrayOf(0x55, 0, 0, 0, 1, 0x66)
        val overlayPayload =
            NodeSpec(
                "__overlay__",
                children =
                    listOf(
                        NodeSpec("child", mapOf("phandle" to cell(1), "link" to localReference))))
        val fragment = NodeSpec("fragment@0", mapOf("target" to cell(5)), listOf(overlayPayload))
        val fixupChild = NodeSpec("child", mapOf("link" to cells(1)))
        val fixupPayload = NodeSpec("__overlay__", children = listOf(fixupChild))
        val fixupFragment = NodeSpec("fragment@0", children = listOf(fixupPayload))
        val overlayBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            fragment,
                            NodeSpec("__local_fixups__", children = listOf(fixupFragment)))))
        val overlay = input(1, overlayBytes)
        val original = prop(overlay.tree, "/fragment@0/__overlay__/child", "link").bytes.copyOf()

        val result = composer().apply(base, listOf(overlay))

        assertArrayEquals(cell(6), prop(result, "/soc/child", "phandle").bytes)
        assertEquals(
            6L,
            ByteBuffer.wrap(prop(result, "/soc/child", "link").bytes, 1, 4)
                .order(ByteOrder.BIG_ENDIAN)
                .int
                .toLong())
        assertArrayEquals(
            original, prop(overlay.tree, "/fragment@0/__overlay__/child", "link").bytes)
        assertEquals(
            OverlayComposer.Recipe.OVERLAY_LOCAL_FIXUP,
            result.origins.getValue(OverlayComposer.PropertyKey("/soc/child", "link")).recipe)
    }

    /** Verifies that existing base phandle wins and matching overlay local references follow it. */
    @Test
    fun existingBasePhandleWinsAndMatchingOverlayLocalReferencesFollowIt() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "soc",
                                    children =
                                        listOf(NodeSpec("device", mapOf("phandle" to cell(9)))))))))
        val notifier =
            NodeSpec(
                "fragment@0",
                mapOf("target-path" to text("/soc")),
                listOf(
                    NodeSpec(
                        "__overlay__",
                        children = listOf(NodeSpec("notifier", mapOf("peer" to cell(1)))))))
        val device =
            NodeSpec(
                "fragment@1",
                mapOf("target-path" to text("/soc")),
                listOf(
                    NodeSpec(
                        "__overlay__",
                        children = listOf(NodeSpec("device", mapOf("phandle" to cell(1)))))))
        val localFixups =
            NodeSpec(
                "__local_fixups__",
                children =
                    listOf(
                        NodeSpec(
                            "fragment@0",
                            children =
                                listOf(
                                    NodeSpec(
                                        "__overlay__",
                                        children =
                                            listOf(
                                                NodeSpec("notifier", mapOf("peer" to cell(0)))))))))
        val overlay =
            input(1, image(NodeSpec("", children = listOf(notifier, device, localFixups))))

        val result = composer().apply(base, listOf(overlay))

        assertArrayEquals(cell(9), prop(result, "/soc/device", "phandle").bytes)
        assertArrayEquals(cell(9), prop(result, "/soc/notifier", "peer").bytes)
        assertEquals(
            OverlayComposer.Recipe.OVERLAY_LOCAL_FIXUP,
            result.origins.getValue(OverlayComposer.PropertyKey("/soc/notifier", "peer")).recipe)
        assertTrue(
            result.origins
                .getValue(OverlayComposer.PropertyKey("/soc/notifier", "peer"))
                .controls
                .any { it.name == "phandle" && it.path == "/soc/device" })
    }

    /** Verifies that external fixup resolves base symbol and carries original leaf recipe. */
    @Test
    fun externalFixupResolvesBaseSymbolAndCarriesOriginalLeafRecipe() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec("soc", mapOf("phandle" to cell(23))),
                                NodeSpec("__symbols__", mapOf("uart" to text("/soc")))))))
        val overlayBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/soc")),
                                listOf(
                                    NodeSpec(
                                        "__overlay__",
                                        children =
                                            listOf(NodeSpec("child", mapOf("link" to cell(0))))))),
                            NodeSpec(
                                "__fixups__",
                                mapOf("uart" to text("/fragment@0/__overlay__/child:link:0"))))))
        val overlay = input(1, overlayBytes, 1000)

        val result = composer().apply(base, listOf(overlay))

        assertArrayEquals(cell(23), prop(result, "/soc/child", "link").bytes)
        val origin = result.origins.getValue(OverlayComposer.PropertyKey("/soc/child", "link"))
        assertEquals(overlay.child, origin.child)
        assertEquals(
            1000L + prop(overlay.tree, "/fragment@0/__overlay__/child", "link").offset,
            origin.rootOffset)
        assertEquals(OverlayComposer.Recipe.OVERLAY_EXTERNAL_FIXUP, origin.recipe)
    }

    /** Verifies that identical translated symbols are idempotent but unequal translations fail. */
    @Test
    fun identicalTranslatedSymbolsAreIdempotentButUnequalTranslationsFail() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec("soc"),
                                NodeSpec("other"),
                                NodeSpec("__symbols__", mapOf("shared" to text("/soc")))))))
        val same =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(NodeSpec("__overlay__"))),
                                NodeSpec(
                                    "__symbols__",
                                    mapOf("shared" to text("/fragment@0/__overlay__")))))))
        val sameResult = composer().apply(base, listOf(same))
        assertArrayEquals(text("/soc"), prop(sameResult.tree, "/__symbols__", "shared").bytes)

        val conflict =
            input(
                2,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/other")),
                                    listOf(NodeSpec("__overlay__"))),
                                NodeSpec(
                                    "__symbols__",
                                    mapOf("shared" to text("/fragment@0/__overlay__")))))))
        val failure =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(conflict))
            }
        assertEquals("device_tree.overlay.symbol_conflict", failure.code)
        assertEquals(base.tree.nodes.size, sameResult.tree.nodes.size)
    }

    /** Verifies that failed later overlay does not expose earlier composition or mutate trees. */
    @Test
    fun failedLaterOverlayDoesNotExposeEarlierCompositionOrMutateTrees() {
        val base = input(0, image(NodeSpec("", children = listOf(NodeSpec("soc")))))
        val good =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(NodeSpec("__overlay__", mapOf("x" to cell(1)))))))))
        val bad =
            input(
                2,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/missing")),
                                    listOf(NodeSpec("__overlay__", mapOf("y" to cell(2)))))))))
        val originalBasePaths = base.tree.nodePaths.toList()
        val originalGoodBytes = prop(good.tree, "/fragment@0/__overlay__", "x").bytes.copyOf()

        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(good, bad))
            }

        assertEquals("device_tree.overlay.target_path_missing", error.code)
        assertEquals(originalBasePaths, base.tree.nodePaths)
        assertArrayEquals(originalGoodBytes, prop(good.tree, "/fragment@0/__overlay__", "x").bytes)
    }

    /** Verifies that local fixup cell may be unaligned but must fit completely. */
    @Test
    fun localFixupCellMayBeUnalignedButMustFitCompletely() {
        val base =
            input(
                0,
                image(
                    NodeSpec("", children = listOf(NodeSpec("soc", mapOf("phandle" to cell(5)))))))
        val value = byteArrayOf(9, 0, 0, 0, 1, 7)
        val makeOverlay = { offset: Long ->
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/soc")),
                                listOf(NodeSpec("__overlay__", mapOf("ref" to value)))),
                            NodeSpec(
                                "__local_fixups__",
                                children =
                                    listOf(
                                        NodeSpec(
                                            "fragment@0",
                                            children =
                                                listOf(
                                                    NodeSpec(
                                                        "__overlay__",
                                                        mapOf("ref" to cell(offset))))))))))
        }
        val good = input(1, makeOverlay(1))
        val result = composer().apply(base, listOf(good))
        assertArrayEquals(byteArrayOf(9, 0, 0, 0, 6, 7), prop(result, "/soc", "ref").bytes)
        assertFalse(
            result.origins.getValue(OverlayComposer.PropertyKey("/soc", "ref")).exactSourceBytes)
        assertEquals(
            OverlayComposer.Recipe.OVERLAY_LOCAL_FIXUP,
            result.origins.getValue(OverlayComposer.PropertyKey("/soc", "ref")).recipe)
        val bad = input(2, makeOverlay(4))
        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(bad))
            }
        assertEquals("device_tree.overlay.local_fixup_offset_range", error.code)
    }

    /** Verifies that freeze records private exact source byte equality and original range. */
    @Test
    fun freezeRecordsPrivateExactSourceByteEqualityAndOriginalRange() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "", children = listOf(NodeSpec("soc", mapOf("status" to text("base")))))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(
                                        NodeSpec(
                                            "__overlay__", mapOf("status" to text("overlay")))))))),
                300)
        val source = prop(overlay.tree, "/fragment@0/__overlay__", "status")

        val result = composer().apply(base, listOf(overlay))

        val origin = result.origins.getValue(OverlayComposer.PropertyKey("/soc", "status"))
        assertTrue(origin.exactSourceBytes)
        assertEquals(overlay.child, origin.child)
        assertEquals(source.offset, origin.viewOffset)
        assertEquals(300L + source.offset, origin.rootOffset)
        assertEquals(source.bytes.size, origin.length)
        assertArrayEquals(source.bytes, prop(result, "/soc", "status").bytes)
    }

    /** Verifies that overlay symbols are translated to merged target paths. */
    @Test
    fun overlaySymbolsAreTranslatedToMergedTargetPaths() {
        val base = input(0, image(NodeSpec("", children = listOf(NodeSpec("soc")))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(
                                        NodeSpec(
                                            "__overlay__", children = listOf(NodeSpec("device"))))),
                                NodeSpec(
                                    "__symbols__",
                                    mapOf(
                                        "device_label" to
                                            text("/fragment@0/__overlay__/device")))))))

        val result = composer().apply(base, listOf(overlay))

        assertTrue("/soc/device" in result.tree.nodePaths)
        assertArrayEquals(text("/soc/device"), prop(result, "/__symbols__", "device_label").bytes)
        val origin =
            result.origins.getValue(OverlayComposer.PropertyKey("/__symbols__", "device_label"))
        assertEquals(prop(overlay.tree, "/__symbols__", "device_label").bytes.size, origin.length)
        assertTrue(origin.length != prop(result, "/__symbols__", "device_label").bytes.size)
        assertFalse("/__fixups__" in result.tree.nodePaths)
        assertFalse("/fragment@0" in result.tree.nodePaths)
    }

    /** Verifies that nonstandard fragment names are accepted but targets resolve before merge. */
    @Test
    fun nonstandardFragmentNamesAreAcceptedButTargetsResolveBeforeMerge() {
        val base =
            input(
                0,
                image(
                    NodeSpec("", children = listOf(NodeSpec("soc", mapOf("phandle" to cell(5)))))))
        val first =
            NodeSpec(
                "section-a",
                mapOf("target-path" to text("/soc")),
                listOf(
                    NodeSpec(
                        "__overlay__",
                        children = listOf(NodeSpec("new-node", mapOf("phandle" to cell(1)))))))
        val second =
            NodeSpec(
                "section-b",
                mapOf("target" to cell(6)),
                listOf(NodeSpec("__overlay__", mapOf("arrived" to cell(1)))))
        val overlay = input(1, image(NodeSpec("", children = listOf(first, second))))

        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(overlay))
            }

        assertEquals("device_tree.overlay.target_phandle_missing", error.code)
    }

    /** Verifies that later overlay can target node created by earlier overlay. */
    @Test
    fun laterOverlayCanTargetNodeCreatedByEarlierOverlay() {
        val base =
            input(
                0,
                image(
                    NodeSpec("", children = listOf(NodeSpec("soc", mapOf("phandle" to cell(5)))))))
        val firstOverlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(
                                        NodeSpec(
                                            "__overlay__",
                                            children =
                                                listOf(
                                                    NodeSpec(
                                                        "new-node",
                                                        mapOf("phandle" to cell(1)))))))))))
        val secondOverlay =
            input(
                2,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target" to cell(6)),
                                    listOf(
                                        NodeSpec("__overlay__", mapOf("arrived" to cell(1)))))))))

        val result = composer().apply(base, listOf(firstOverlay, secondOverlay))

        assertArrayEquals(cell(1), prop(result, "/soc/new-node", "arrived").bytes)
    }

    /** Verifies that malformed overlay symbol path fails closed. */
    @Test
    fun malformedOverlaySymbolPathFailsClosed() {
        val base = input(0, image(NodeSpec("", children = listOf(NodeSpec("soc")))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(
                                        NodeSpec(
                                            "__overlay__", children = listOf(NodeSpec("device"))))),
                                NodeSpec(
                                    "__symbols__",
                                    mapOf("bad" to text("/fragment@0/not-overlay/device")))))))

        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(overlay))
            }

        assertEquals("device_tree.overlay.overlay_symbol_path", error.code)
    }

    /** Verifies that empty external fixups do not require symbols or phandle space. */
    @Test
    fun emptyExternalFixupsDoNotRequireSymbolsOrPhandleSpace() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(NodeSpec("soc", mapOf("phandle" to cell(0xffff_fffeL)))))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/soc")),
                                    listOf(NodeSpec("__overlay__", mapOf("value" to cell(2))))),
                                NodeSpec("__fixups__")))))

        val result = composer().apply(base, listOf(overlay))

        assertArrayEquals(cell(2), prop(result, "/soc", "value").bytes)
    }

    /** Verifies that freeze preserves FDT preorder for base and no op overlay. */
    @Test
    fun freezePreservesFdtPreorderForBaseAndNoOpOverlay() {
        val baseBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec("a", children = listOf(NodeSpec("child"))),
                            NodeSpec("b"),
                            NodeSpec("memory", mapOf("device_type" to text("memory"))),
                            NodeSpec("memory@1", mapOf("device_type" to text("memory"))),
                            NodeSpec(
                                "reserved-memory",
                                children = listOf(NodeSpec("first@0"), NodeSpec("second@0"))),
                        )))
        val noOpOverlayBytes =
            image(
                NodeSpec(
                    "",
                    children =
                        listOf(
                            NodeSpec(
                                "fragment@0",
                                mapOf("target-path" to text("/")),
                                children = listOf(NodeSpec("__overlay__"))),
                        )))
        val base = input(0, baseBytes)
        val noOpOverlay = input(1, noOpOverlayBytes)
        val expectedPreorder =
            listOf(
                "/",
                "/a",
                "/a/child",
                "/b",
                "/memory",
                "/memory@1",
                "/reserved-memory",
                "/reserved-memory/first@0",
                "/reserved-memory/second@0")

        assertEquals(expectedPreorder, base.tree.nodePaths)
        val result = composer().apply(base, listOf(noOpOverlay))

        assertEquals(expectedPreorder, result.tree.nodePaths)
    }

    /** Verifies that deeply nested valid tree uses iterative overlay operations. */
    @Test
    fun deeplyNestedValidTreeUsesIterativeOverlayOperations() {
        val depth = 1800
        val pathBuilder = StringBuilder()
        val nodes = ArrayList<FdtParser.Node>(depth + 1)
        nodes.add(FdtParser.Node("/", 0))
        repeat(depth) { index ->
            pathBuilder.append("/n")
            nodes.add(FdtParser.Node(pathBuilder.toString(), index.toLong()))
        }
        val deepPath = pathBuilder.toString()
        val base = input(0, FdtParser.Tree(emptyList(), nodes, 40))
        val deepPatch =
            NodeSpec(
                "__overlay__",
                children =
                    listOf(
                        NodeSpec("a", children = listOf(NodeSpec("b", mapOf("value" to cell(9)))))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text(deepPath)),
                                    listOf(deepPatch))))))

        val result = composer().apply(base, listOf(overlay))

        assertArrayEquals(cell(9), prop(result, "$deepPath/a/b", "value").bytes)
        assertEquals(depth + 3, result.tree.nodes.size)
    }

    /** Verifies that phandle definitions must be unique and aliases agree. */
    @Test
    fun phandleDefinitionsMustBeUniqueAndAliasesAgree() {
        val base =
            input(
                0,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec("a", mapOf("phandle" to cell(5))),
                                NodeSpec("b", mapOf("linux,phandle" to cell(5)))))))
        val overlay =
            input(
                1,
                image(
                    NodeSpec(
                        "",
                        children =
                            listOf(
                                NodeSpec(
                                    "fragment@0",
                                    mapOf("target-path" to text("/a")),
                                    listOf(NodeSpec("__overlay__", mapOf("x" to cell(1)))))))))

        val error =
            assertThrows(OverlayComposer.Failure::class.java) {
                composer().apply(base, listOf(overlay))
            }

        assertEquals("device_tree.overlay.phandle_duplicate", error.code)
    }
}
