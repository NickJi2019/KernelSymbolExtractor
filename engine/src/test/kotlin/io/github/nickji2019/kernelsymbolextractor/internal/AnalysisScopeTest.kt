package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.QueryPlanner
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialGraph
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialChildKey
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialChildTerminal
import io.github.nickji2019.kernelsymbolextractor.internal.session.ImagePreparer
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AnalysisScopeTest {
    @Test fun materialGraphSharesOneRootLeaseAndKeepsSiblingChildrenSeparate() {
        var opens = 0
        var closes = 0
        val source = ArtifactSource {
            opens++
            object : ArtifactSource.ReadLease {
                override fun size() = 0L
                override fun readFully(offset: Long, length: Int): ByteChunk = error("empty source")
                override fun close() { closes++ }
            }
        }
        val rawBtf = KernelInput.rawBtf(source, BtfTarget.AARCH64_LE)
        val symbolMap = KernelInput.systemMap(source)
        val graph = MaterialGraph(listOf(rawBtf, symbolMap), ScratchImageFaults.NONE,
            ImagePreparer { _, _, _, _ -> error("no image in this fixture") })
        assertEquals(1, graph.rootsInCallerOrder().size)
        val root = graph.rootsInCallerOrder().single()
        assertEquals(listOf(rawBtf, symbolMap), root.inputs())

        assertTrue(root.beginBtfConversion(SourceKind.RAW_BTF, BtfTarget.AARCH64_LE))
        assertFalse(root.beginBtfConversion(SourceKind.RAW_BTF, BtfTarget.AARCH64_LE))
        val symbolInput = SymbolInput.SystemMap(source)
        assertTrue(root.beginSymbol(symbolInput))
        assertFalse(root.beginSymbol(symbolInput))
        root.recordBtfTerminal(SourceKind.RAW_BTF, BtfTarget.AARCH64_LE,
            MaterialChildTerminal(SourceState.READY, "fixture.btf_ready"))
        root.recordSymbolTerminal(symbolInput, SourceState.EMPTY, "fixture.empty")
        assertEquals(SourceState.READY, root.terminal(
            MaterialChildKey.Btf(SourceKind.RAW_BTF, BtfTarget.AARCH64_LE))?.state)
        assertEquals(SourceState.EMPTY, root.terminal(
            MaterialChildKey.Symbol(symbolInput))?.state)

        val result = graph.withOpenRoots({ source, callback -> EngineBridge.withSource(source, callback) },
            java.util.function.Function { roots ->
                assertEquals(1, roots.size)
                assertSame(root, roots.single())
                "done"
            })
        assertEquals("done", result)
        assertEquals(1, opens)
        assertEquals(1, closes)
    }

    @Test fun plannerKeepsCallerOrderAndAddsExactDeduplicatedDependencies() {
        val scope = FactScope.kernelModule("vendor")
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val first = FactQuery.initializedObject(scope, "init_cred", "cred", policy)
        val second = FactQuery.initializedObject(scope, "init_cred", "task_struct", policy)
        val top = FactQuery.memberOffset(scope, "task_struct", "cred")
        val graph = QueryPlanner.plan(AnalysisRequest.of(first, top, second))

        assertEquals(listOf(first, top, second), graph.callerQueries)
        assertEquals(listOf(first, top, second,
            FactQuery.structLayout(scope, "cred", policy),
            FactQuery.symbol(scope, "init_cred", AddressSpace.TEXT_RELATIVE, policy),
            FactQuery.structLayout(scope, "task_struct", policy)),
            graph.plannedRequest.queries())
        assertEquals(4, graph.edges.size)
        assertEquals(graph.edges[1].nodeKey, graph.edges[3].nodeKey)
        assertNotEquals(graph.edges[1].key, graph.edges[3].key)
        assertNotEquals(graph.edges[0].nodeKey, graph.edges[2].nodeKey)
    }

    @Test fun dependencyNodesKeepScopeAndVerificationAsPartOfIdentity() {
        val firstScope = FactScope.kernelModule("one")
        val secondScope = FactScope.kernelModule("two")
        val firstPolicy = VerificationPolicy.RequireIndependentFamilies(1)
        val secondPolicy = VerificationPolicy.RequireIndependentFamilies(2)
        val first = FactQuery.initializedObject(firstScope, "init_cred", "cred", firstPolicy)
        val second = FactQuery.initializedObject(secondScope, "init_cred", "cred", secondPolicy)
        val graph = QueryPlanner.plan(AnalysisRequest.of(first, second))

        assertEquals(4, graph.hiddenQueries.size)
        assertEquals(4, graph.edges.map { it.nodeKey }.distinct().size)
    }
}
