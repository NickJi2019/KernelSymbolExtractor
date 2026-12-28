/*
 * Tests analysis planning, dependency identity, and physical-layout query reuse.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.TestSources

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import io.github.nickji2019.kernelsymbolextractor.internal.session.QueryPlanner
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks analysis-scope planning and exact dependency deduplication. */
class AnalysisScopeTest {
    /** Verifies planning preserves caller order and adds only exact deduplicated dependencies. */
    @Test
    fun plannerKeepsCallerOrderAndAddsExactDeduplicatedDependencies() {
        val scope = FactScope.kernelModule("vendor")
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val first = FactQuery.initializedObject(scope, "init_cred", "cred", policy)
        val second = FactQuery.initializedObject(scope, "init_cred", "task_struct", policy)
        val top = FactQuery.memberOffset(scope, "task_struct", "cred")
        val graph = QueryPlanner.plan(AnalysisRequest.of(first, top, second))

        assertEquals(listOf(first, top, second), graph.callerQueries)
        assertEquals(
            listOf(
                first,
                top,
                second,
                FactQuery.structLayout(scope, "cred", policy),
                FactQuery.symbol(scope, "init_cred", AddressSpace.TEXT_RELATIVE, policy),
                FactQuery.structLayout(scope, "task_struct", policy)),
            graph.plannedRequest.queries())
        assertEquals(4, graph.edges.size)
        assertEquals(graph.edges[1].nodeKey, graph.edges[3].nodeKey)
        assertNotEquals(graph.edges[1].key, graph.edges[3].key)
        assertNotEquals(graph.edges[0].nodeKey, graph.edges[2].nodeKey)
    }

    /** Verifies dependency identity includes scope and verification policy. */
    @Test
    fun dependencyNodesKeepScopeAndVerificationAsPartOfIdentity() {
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

    /** Verifies physical-layout queries preplan one hidden payload query per distinct view. */
    @Test
    fun physicalLayoutQueriesPreplanOneHiddenPayloadQueryPerDistinctView() {
        val source = ArtifactSource { error("planning must not open a source") }
        val input = TestSources.inputRawFdt(source)
        val view = DeviceTreeView.base(DeviceTreeChild.index(input, 0))
        val region = FactQuery.physicalRegion(view, "Kernel")
        val load = FactQuery.kernelPhysicalLoad(view)
        val offset = FactQuery.kernelPhysicalOffset(view)
        val payload = FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload")

        val graph = QueryPlanner.plan(AnalysisRequest.of(region, load, offset))

        assertEquals(listOf(region, load, offset, payload), graph.plannedRequest.queries())
        assertEquals(listOf(payload), graph.hiddenQueries)
        assertSame(graph.plannedRequest.queries().last(), graph.hiddenQueries.single())
        assertEquals(listOf(region, load, offset), graph.callerQueries)
    }

    /** Verifies an explicit caller payload query is reused while distinct views remain separate. */
    @Test
    fun physicalLayoutReusesExplicitCallerPayloadQueryAndKeepsDistinctViewsSeparate() {
        val source = ArtifactSource { error("planning must not open a source") }
        val input = TestSources.inputRawFdt(source)
        val firstView = DeviceTreeView.base(DeviceTreeChild.index(input, 0))
        val secondView = DeviceTreeView.base(DeviceTreeChild.index(input, 1))
        val payload = FactQuery.deviceTreeProperty(firstView, "/sw/uefi/uefiplat", "payload")
        val region = FactQuery.physicalRegion(firstView, "Kernel")
        val load = FactQuery.kernelPhysicalLoad(firstView)
        val otherLoad = FactQuery.kernelPhysicalLoad(secondView)

        val graph = QueryPlanner.plan(AnalysisRequest.of(region, payload, load, otherLoad))

        assertEquals(
            listOf(
                region,
                payload,
                load,
                otherLoad,
                FactQuery.deviceTreeProperty(secondView, "/sw/uefi/uefiplat", "payload")),
            graph.plannedRequest.queries())
        assertEquals(listOf(graph.plannedRequest.queries().last()), graph.hiddenQueries)
        assertSame(payload, graph.plannedRequest.queries()[1])
        assertEquals(0, graph.hiddenQueries.count { it == payload })
    }
}
