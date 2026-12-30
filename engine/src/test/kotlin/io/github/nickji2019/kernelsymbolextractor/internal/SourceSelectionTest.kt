package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace.*
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedOperation
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.internal.input.SourceCapabilities
import io.github.nickji2019.kernelsymbolextractor.internal.session.DeviceTreeSelection
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceSelection
import io.github.nickji2019.kernelsymbolextractor.testing.CodeRuleFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SourceSelectionTest {
    private val input = ArtifactSource { error("static planning opened the source") }
    private val image = TestSources.arm64Image(input)
    private val boot = TestSources.androidBoot(input)
    private val elf = TestSources.elfVmlinux(input)
    private val raw = TestSources.rawBtf(input, BtfTarget.AARCH64_LE)
    private val map = TestSources.systemMap(input)
    private val runtime = TestSources.procKallsyms(input)
    private val rules = CodeRuleFixtures.existingRules()
    private val disabled = CodeRuleSet(emptyList())
    private val module = FactScope.kernelModule("vendor")
    private val prio = FactQuery.memberOffset("task_struct", "prio")

    private fun PreparedSelection.operations() = roots.map { root ->
        root.needs.map { it.operation }.toSet()
    }

    @Test
    fun inputAndOperationCanIndependentlyChangeTheirResourceFamily() {
        val need = SourceSelection.Need(BTF, prio, prio)
        fun selected(offered: SourceCapabilities, accepted: SourceCapabilities): Boolean {
            val selection = SourceSelection(listOf(image)) { setOf(offered) }
            selection.bind(need, setOf(accepted))
            return selection.snapshot().single().needs.isNotEmpty()
        }
        val table = SourceCapabilities.BTF
        val tree = SourceCapabilities.TREE
        assertTrue(selected(table, table))
        assertFalse(selected(tree, table))
        assertTrue(selected(tree, tree))
        assertFalse(selected(table, tree))
    }

    @Test
    fun unknownImageContentDoesNotExcludeBtfOrTriggerSymbolDiscovery() {
        val sources = listOf(boot, image, image, elf, raw, map)
        for (query in listOf(FactQuery.memberOffset("task_struct", "prio", BTF),
                FactQuery.memberOffset("task_struct", "unmatched"),
                FactQuery.memberOffset(module, "task_struct", "prio"))) {
            val plan = PreparedSelection.plan(sources, AnalysisRequest.of(query), rules)
            assertEquals(listOf(0, 1, 3, 4, 5), plan.roots.map { it.ordinal })
            assertEquals(List(4) { setOf(BTF) } + listOf(emptySet<ProviderKind>()), plan.operations())
            assertTrue(plan.graph.hiddenQueries.isEmpty())
        }
    }

    @Test
    fun preparedSymbolsRespectAddressAndScopeWithoutSelectingTypeWork() {
        val text = TestSources.kallsymsText(input, RUNTIME_VIRTUAL)
        val roots = listOf(image, elf, map, runtime, text, raw)
        fun selected(query: FactQuery<*>) =
            PreparedSelection.plan(roots, AnalysisRequest.of(query), rules).roots
                .filter { it.needs.isNotEmpty() }.map {
                    assertEquals(SYMBOL, it.needs.single().operation)
                    it.ordinal
                }
        assertEquals(listOf(0, 1, 2), selected(FactQuery.symbol("x", STATIC_VIRTUAL)))
        assertEquals(listOf(3, 4), selected(FactQuery.symbol("x", RUNTIME_VIRTUAL)))
        assertEquals(listOf(0, 1, 2, 3, 4), selected(FactQuery.symbol("x", TEXT_RELATIVE)))
        assertTrue(selected(FactQuery.symbol(module, "x", TEXT_RELATIVE)).isEmpty())
    }

    @Test
    fun unavailableCodeDoesNotActivateItsSymbols() {
        val only = FactQuery.memberOffset("task_struct", "prio", ARM64_DISASSEMBLY)
        val request = AnalysisRequest.of(only)
        for (plan in listOf(
            PreparedSelection.plan(listOf(elf, map), request, rules),
            PreparedSelection.plan(listOf(image, map), request, disabled),
            PreparedSelection.plan(emptyList(), request, rules))) {
            assertTrue(plan.roots.all { it.needs.isEmpty() })
            assertEquals(request, plan.graph.plannedRequest)
        }
        val defaults = PreparedSelection.plan(listOf(image, map), AnalysisRequest.of(prio), disabled)
        assertEquals(listOf(setOf(BTF), emptySet()), defaults.operations())
    }

    @Test
    fun exactImageDemandIncludesImplicitRulesButNeverRestrictsNeighbors() {
        val pid = FactQuery.memberOffset("task_struct", "pid")
        val exact = FactQuery.symbol("init_task", STATIC_VIRTUAL)
        val plan = PreparedSelection.plan(listOf(image, raw), AnalysisRequest.of(pid, exact), rules)
        val names = plan.roots[0].needs.map { it.query }.filterIsInstance<FactQuery.SymbolLookup>()
        assertEquals(setOf("init_task", "bpf_get_current_pid_tgid"), names.map { it.symbolName() }.toSet())
        assertFalse(plan.roots[1].needs.any { it.operation == SYMBOL })
        val neighbor = FactQuery.symbolNeighbor(UInt64.fromBits(4096), STATIC_VIRTUAL, SymbolNeighborDirection.AFTER)
        val mixed = PreparedSelection.plan(listOf(image), AnalysisRequest.of(exact, neighbor), disabled)
        assertTrue(mixed.roots.single().needs.any { it.query == neighbor })
        assertTrue(mixed.roots.single().needs.any { it.query == exact })
    }

    @Test
    fun directAndRuleConsumersShareOneCanonicalSymbolAcrossRoots() {
        val pid = FactQuery.memberOffset("task_struct", "pid")
        val tgid = FactQuery.memberOffset("task_struct", "tgid")
        val symbol = FactQuery.symbol("bpf_get_current_pid_tgid", TEXT_RELATIVE, SYMBOL)
        val request = AnalysisRequest.of(pid, tgid, symbol)
        val plan = PreparedSelection.plan(listOf(raw, image, map, elf, runtime), request, rules)
        assertEquals(request, plan.graph.plannedRequest)
        assertEquals(listOf(setOf(BTF), setOf(BTF, SYMBOL, ARM64_DISASSEMBLY),
            setOf(SYMBOL), setOf(BTF, SYMBOL), setOf(SYMBOL)), plan.operations())
        for (root in plan.roots.drop(1)) {
            val names = root.needs.filter { it.operation == SYMBOL }
            assertEquals(listOf(symbol, pid, tgid), names.map { it.consumer })
            names.forEach { assertSame(symbol, it.query); assertFalse(it.conditional) }
        }
        assertEquals(listOf(pid, tgid), plan.roots[1].needs.filter { it.conditional }.map { it.query })
    }

    @Test
    fun onlyObjectBytesRequireAMappedImage() {
        val obj = FactQuery.initializedObject("init_cred", "cred")
        val scoped = FactQuery.initializedObject(module, "init_cred", "cred", obj.verification())
        val sources = listOf(raw, map, image, elf)
        val request = AnalysisRequest.of(obj, scoped)
        val absent = PreparedSelection.plan(sources, request, rules, setOf(elf))
        assertEquals(listOf(setOf(BTF), setOf(SYMBOL), setOf(BTF, SYMBOL),
            setOf(BTF, SYMBOL)), absent.operations())
        assertEquals(4, absent.graph.edges.size)
        val plan = PreparedSelection.plan(sources, request, rules, setOf(image))
        assertEquals(absent.graph.edges, plan.graph.edges)
        assertEquals(listOf(setOf(BTF), setOf(SYMBOL), setOf(BTF, SYMBOL, STATIC_DATA),
            setOf(BTF, SYMBOL)), plan.operations())
        assertEquals(listOf(obj, scoped), plan.roots.first().needs.map { it.consumer })
        assertSame(obj, plan.roots[1].needs.single().consumer)
        assertEquals(STATIC_DATA, plan.roots[2].needs.single { it.conditional }.operation)
    }

    @Test
    fun unmappedObjectStillProjectsBothSupportsAndPropagatesLayoutFailure() {
        val obj = FactQuery.initializedObject("init_cred", "cred")
        val request = AnalysisRequest.of(obj)
        val explicit = EngineBridge.planPreparedAnalysis(request)
        val selected = PreparedSelection.plan(listOf(raw, map), request, disabled).graph
        val producer = explicit.merge().producer()
        fun failLayout(graph: FactDependencyGraph): FactResult<*> {
            val layout = graph.hiddenQueries.filterIsInstance<FactQuery.StructLayout>().single()
            val failure = FactResult<FactValue.StructLayoutValue>(
                FactState.FAILED, false, emptyList(), emptyList(), emptyList())
            graph.record(ObservationBatch(AnalysisRequest.of(layout), producer, BTF,
                listOf(FactEntry(layout, failure)), emptyList(), emptyList()))
            return graph.merge().result(obj)
        }
        assertEquals(explicit.merge().result(obj), selected.merge().result(obj))
        val actual = failLayout(selected)
        assertEquals(failLayout(explicit), actual)
        assertEquals(FactState.FAILED, actual.state())
        assertEquals(selected.hiddenQueries, actual.supportingFacts().map { it.query() })
    }

    @Test
    fun treeDeclarationsKeepTheSelectedViewAndOrderedChildIdentities() {
        val base = DeviceTreeChild.index(KernelInput.vendorBoot(TestSources.vendorBoot(input)), 1)
        val overlays = KernelInput.dtbo(TestSources.dtbo(input))
        val second = DeviceTreeChild.index(overlays, 2)
        val first = DeviceTreeChild.index(overlays, 0)
        val view = DeviceTreeView.overlay(base, listOf(second, first))
        val queries = listOf(FactQuery.deviceTreeNode(view, "/"),
            FactQuery.deviceTreeProperty(view, "/", "model"), FactQuery.deviceTreeCompatible(view, "/"),
            FactQuery.deviceTreeMemory(view), FactQuery.deviceTreeReservedMemory(view))
        for (query in queries) assertSame(view, DeviceTreeSelection.selectedView(query))
        val excluded = FactQuery.DeviceTreeNode(FactScope.kernelImage(), view, "/", ProviderSelection.of(BTF))
        assertNull(DeviceTreeSelection.selectedView(excluded))
        assertNull(DeviceTreeSelection.selectedView(FactQuery.kernelPhysicalLoad(view)))
        assertSame(base, DeviceTreeSelection.selectedChildren(DeviceTreeView.base(base)).single())
        val selected = DeviceTreeSelection.selectedChildren(view)
        assertEquals(3, selected.size)
        assertSame(base, selected[0])
        assertSame(second, selected[1])
        assertSame(first, selected[2])
    }

    @Test
    fun physicalUsesOnlyBoundViewAndTreeDoesNotActivatePhysical() {
        val base = TestSources.vendorBoot(input)
        val first = TestSources.dtbo(input)
        val second = TestSources.dtbo(input)
        val view = DeviceTreeView.overlay(DeviceTreeChild.index(KernelInput.vendorBoot(base), 1),
            listOf(first, second).map { DeviceTreeChild.index(KernelInput.dtbo(it), 0) })
        val roots = listOf(second, TestSources.dtbo(input), boot, first, base, TestSources.iomem(input))
        val property = FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload")
        val load = FactQuery.kernelPhysicalLoad(view)
        for (caller in listOf(load, property)) {
            val plan = PreparedSelection.plan(roots, AnalysisRequest.of(caller), rules)
            val selected = plan.roots.filter { it.needs.isNotEmpty() }
            assertEquals(listOf(0, 3, 4), selected.map { it.ordinal })
            selected.forEach {
                val need = it.needs.single()
                assertSame(caller, need.consumer)
                assertEquals(DEVICE_TREE, need.operation)
                assertEquals(property, need.query)
                assertSame(view, (need.query as FactQuery.DeviceTreeProperty).view())
            }
        }
    }

    @Test
    fun emptyAttributionMatchesEveryLegacyPairIncludingNonExecutableResources() {
        for (source in SourceKind.values()) {
            val expected = when (source) {
                SourceKind.ANDROID_BOOT, SourceKind.ARM64_IMAGE, SourceKind.ELF_VMLINUX ->
                    setOf(BTF, SYMBOL, STATIC_DATA)
                SourceKind.RAW_BTF, SourceKind.SYSFS_BTF_VMLINUX -> setOf(BTF)
                SourceKind.SYSTEM_MAP, SourceKind.KALLSYMS_TEXT, SourceKind.PROC_KALLSYMS -> setOf(SYMBOL)
                SourceKind.IOMEM -> setOf(PHYSICAL_LAYOUT)
                SourceKind.RAW_FDT, SourceKind.DTBO, SourceKind.VENDOR_BOOT, SourceKind.ELF_DEVICE_TREES ->
                    setOf(DEVICE_TREE)
            }
            val actual = PreparedOperation.emptyProviders(source, AnalysisRequest.of(prio))
            assertEquals(expected, actual.toSet(), source.name)
        }
    }

    @Test
    fun emptyProjectionRespectsRequestOrderAndExclusions() {
        val symbol = FactQuery.symbol("s", TEXT_RELATIVE, SYMBOL)
        val layout = FactQuery.structLayout("task_struct", BTF)
        val onlyCode = FactQuery.memberOffset("task_struct", "pid", ARM64_DISASSEMBLY)
        val request = AnalysisRequest.of(symbol, layout, onlyCode)
        assertEquals(listOf(SYMBOL, BTF), PreparedOperation.emptyProviders(image.kind(), request))
        assertTrue(PreparedOperation.emptyProviders(map.kind(), AnalysisRequest.of(layout)).isEmpty())
        assertTrue(PreparedOperation.emptyProviders(image.kind(), AnalysisRequest.of(onlyCode)).isEmpty())
    }

    @Test
    fun productionImageConsumersAlsoNeedUnconditionalEvidenceFromEveryEligibleRoot() {
        val code = FactQuery.memberOffset("task_struct", "pid", ARM64_DISASSEMBLY)
        val obj = FactQuery.initializedObject("init_cred", "cred")
        val inputs = listOf(image, boot, map, raw, elf)
        for (query in listOf(code, obj)) {
            val plan = PreparedSelection.plan(inputs, AnalysisRequest.of(query), rules, setOf(image, boot))
            for (root in plan.roots.take(2)) {
                val work = root.needs.single { it.conditional }
                assertSame(query, work.consumer)
                assertEquals(if (query === code) ARM64_DISASSEMBLY else STATIC_DATA, work.operation)
                val required = root.needs.filterNot { it.conditional }
                assertEquals(if (query === code) setOf(SYMBOL) else setOf(BTF, SYMBOL),
                    required.map { it.operation }.toSet())
                assertTrue(required.all { it.consumer === query })
            }
            assertFalse(plan.roots.any { it.needs.isNotEmpty() && it.needs.all { n -> n.conditional } })
        }
    }

    @Test
    fun conditionalOnlyAndIndependentNeedsRemainDistinct() {
        val selection = SourceSelection(listOf(image)) { SourceCapabilities.of(it.kind()) }
        val conditional = SourceSelection.Need(ARM64_DISASSEMBLY, prio, prio, true)
        selection.bind(conditional, setOf(SourceCapabilities.IMAGE))
        val before = selection.snapshot()
        val direct = SourceSelection.Need(BTF, prio, prio)
        selection.bind(direct, setOf(SourceCapabilities.BTF))
        assertEquals(listOf(conditional), before.single().needs)
        assertEquals(listOf(conditional, direct), selection.snapshot().single().needs)
    }

    @Test
    fun missingViewIdentityDoesNotSelectAnotherDeclarationOrGuessFromBoot() {
        val referenced = TestSources.rawFdt(input)
        val view = DeviceTreeView.base(DeviceTreeChild.index(KernelInput.rawFdt(referenced), 0))
        val load = FactQuery.kernelPhysicalLoad(view)
        val direct = FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload")
        val request = AnalysisRequest.of(load, direct)
        val absent = PreparedSelection.plan(listOf(boot, TestSources.rawFdt(input)), request, rules)
        assertTrue(absent.roots.all { it.needs.isEmpty() })
        assertEquals(request, absent.graph.plannedRequest)
        val selected = PreparedSelection.plan(listOf(referenced), request, rules)
        val needs = selected.roots.single().needs
        assertEquals(listOf(direct, load), needs.map { it.consumer })
        assertTrue(needs.all { it.query === direct })
    }
    @Test
    fun boundOverlaySharesActualCallerAndHiddenPropertyIdentitiesWithEveryRoot() {
        fun view() = DeviceTreeView.overlay(
            DeviceTreeChild.index(KernelInput.rawFdt(TestSources.rawFdt(input)), 0),
            listOf(DeviceTreeChild.index(KernelInput.dtbo(TestSources.dtbo(input)), 0)))
        fun request(view: DeviceTreeView) = AnalysisRequest.of(
            FactQuery.kernelPhysicalLoad(view), FactQuery.deviceTreeProperty(view, "/", "model"))
        val old = view() as DeviceTreeView.Overlay
        val actual = view()
        val bound = request(actual)
        val sources = listOf(old.baseChild().input().source(), old.overlays().single().input().source())
        val template = PreparedSelection.describe(sources, request(old), disabled, emptySet())
        val selection = template.bind(bound, mapOf(old to actual))
        val hidden = selection.graph.hiddenQueries.single() as FactQuery.DeviceTreeProperty
        assertSame(actual, hidden.view())
        assertSame(hidden, selection.graph.plannedRequest.queries().last())
        assertEquals(2, selection.roots.size)
        for (root in selection.roots) {
            assertEquals(2, root.needs.size)
            val property = root.needs.single { it.query === hidden }
            assertSame(bound.queries()[0], property.consumer)
            val direct = root.needs.single { it.query === bound.queries()[1] }
            assertSame(direct.query, direct.consumer)
        }
    }

    @Test
    fun javaBindingRetainsRootDescriptorsAndExplicitTreeDependency() {
        val tree = TestSources.rawFdt(input)
        val view = DeviceTreeView.base(DeviceTreeChild.index(KernelInput.rawFdt(tree), 0))
        val property = FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload")
        val request = AnalysisRequest.of(property, FactQuery.kernelPhysicalLoad(view))
        val template = PreparedSelection.describe(listOf(tree), request, disabled, emptySet())
        val selection = template.bind()
        assertSame(template.roots, selection.roots)
        assertTrue(selection.graph.hiddenQueries.isEmpty())
        assertTrue(selection.roots.single().needs.all { it.query === property })
    }
}
