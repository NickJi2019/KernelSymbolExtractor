/*
 * Tests analysis planning, dependency identity, and physical-layout query reuse.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.TestSources

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.testing.CodeRuleFixtures
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleDemand
import io.github.nickji2019.kernelsymbolextractor.internal.session.QueryPlanner
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks analysis-scope planning and exact dependency deduplication. */
class AnalysisScopeTest {
    @Test
    fun sameTargetKeepsBothRulesAndSharesOnlyTheirRequirementsAcrossPolicies() {
        val offset = CodePatterns.offset("state")
        fun rule(function: String) = CodeRules.memberOffset("task_struct", "state", offset,
            CodePatterns.returnsAll(CodePatterns.scope(function),
                CodePatterns.globalAddress("init_task"), CodePatterns.load32(offset)))
        val first = rule("get_state")
        val second = rule("read_state")
        val rules = CodeRuleSet(listOf(second, first))
        val ordinary = FactQuery.memberOffset("task_struct", "state")
        val strict = FactQuery.memberOffset("task_struct", "state",
            VerificationPolicy.RequireIndependentFamilies(2))
        val excluded = FactQuery.memberOffset("task_struct", "state", ProviderKind.BTF)
        val request = AnalysisRequest.of(strict, excluded, ordinary)
        val demands = CodeRuleDemand.select(request, rules)
        assertEquals(2, demands.size)
        assertSame(strict, demands[0].query())
        assertSame(ordinary, demands[1].query())
        for (demand in demands) {
            assertEquals(2, demand.matches().size)
            assertSame(second, demand.matches()[0].rule())
            assertSame(first, demand.matches()[1].rule())
        }
        for (i in rules.rules().indices)
            assertSame(demands[0].matches()[i].lookups(), demands[1].matches()[i].lookups())
        val graph = EngineBridge.planPreparedAnalysis(request, rules)
        assertEquals(listOf("read_state", "init_task", "_text", "get_state"),
            graph.hiddenQueries.map { (it as FactQuery.SymbolLookup).symbolName() })
    }

    @Test
    fun codeDependenciesFollowObjectEdgesAndReuseExplicitSymbols() {
        val rules = CodeRuleFixtures.existingRules()
        val pid = FactQuery.memberOffset("task_struct", "pid")
        val tgid = FactQuery.memberOffset("task_struct", "tgid")
        val prio = FactQuery.memberOffset("task_struct", "prio")
        val explicit = FactQuery.symbol("task_prio", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
        val different = FactQuery.symbol("bpf_get_current_pid_tgid", AddressSpace.STATIC_VIRTUAL)
        val obj = FactQuery.initializedObject("init_cred", "cred",
            VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest.of(prio, pid, tgid, explicit, different, obj)
        val base = EngineBridge.planPreparedAnalysis(request)
        val graph = EngineBridge.planPreparedAnalysis(request, rules)
        val required = FactQuery.symbol("bpf_get_current_pid_tgid",
            AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
        assertSame(request, graph.callerRequest)
        assertEquals(base.edges, graph.edges)
        assertEquals(base.hiddenQueries + required, graph.hiddenQueries)
        assertEquals(base.plannedRequest.queries() + required, graph.plannedRequest.queries())
        request.queries().forEachIndexed { i, q -> assertSame(q, graph.plannedRequest.queries()[i]) }
        assertSame(graph.hiddenQueries.last(), graph.plannedRequest.queries().last())
    }

    @Test
    fun globalRulePreservesScopeGlobalAndTextBaseOrder() {
        val offset = CodePatterns.offset("state")
        val pattern = CodePatterns.returnsAll(CodePatterns.scope("get_state"),
            CodePatterns.globalAddress("init_task"), CodePatterns.load32(offset))
        val rules = CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "state", offset, pattern)))
        val query = FactQuery.memberOffset("task_struct", "state")
        val graph = EngineBridge.planPreparedAnalysis(AnalysisRequest.of(query), rules)
        assertEquals(listOf(
            FactQuery.symbol("get_state", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL),
            FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL),
            FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)),
            graph.hiddenQueries)
    }

    @Test
    fun absentExcludedAndUnmatchedRulesLeaveTheTemplateUntouched() {
        val query = FactQuery.memberOffset("task_struct", "prio", ProviderKind.BTF)
        val other = FactQuery.memberOffset("task_struct", "other")
        val request = AnalysisRequest.of(query, other)
        for (rules in listOf(CodeRuleSet(emptyList()), CodeRuleFixtures.existingRules())) {
            val graph = EngineBridge.planPreparedAnalysis(request, rules)
            assertEquals(request, graph.plannedRequest)
            assertTrue(graph.hiddenQueries.isEmpty())
            assertTrue(graph.edges.isEmpty())
        }
    }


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
