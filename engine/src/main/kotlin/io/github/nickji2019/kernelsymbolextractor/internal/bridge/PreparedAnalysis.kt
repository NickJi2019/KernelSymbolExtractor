package io.github.nickji2019.kernelsymbolextractor.internal.bridge


import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleDemand
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** Shared dependency planning and input failure classification for prepared calls. */
internal object PreparedAnalysis {
    /** Returns whether a failure represents resource cleanup failure. */
    @JvmStatic fun isCleanupFailure(failure: Throwable): Boolean = failure is InputCleanupFailed

    /** Returns whether a failure represents a source contract violation. */
    @JvmStatic
    fun isSourceContractFailure(failure: Throwable): Boolean =
        failure is InputFailed && failure.detail.value() == "input.source_contract"

    /** Returns whether a failure represents scratch-resource construction or access failure. */
    @JvmStatic
    fun isScratchResourceFailure(failure: Throwable): Boolean = failure is ScratchResourceFailed

    /** Plans hidden facts without caller-supplied rules. */
    @JvmStatic
    fun planPreparedAnalysis(request: AnalysisRequest): FactDependencyGraph =
        QueryPlanner.plan(request)

    /** Adds rule dependencies to the same plan used by the prepared analyzer. */
    @JvmStatic
    fun planPreparedAnalysis(request: AnalysisRequest, rules: CodeRuleSet): FactDependencyGraph =
        planWithDemands(request, CodeRuleDemand.select(request, rules))

    @JvmStatic
    fun planWithDemands(request: AnalysisRequest, demands: List<CodeRuleDemand>): FactDependencyGraph =
        if (demands.isEmpty()) planPreparedAnalysis(request)
        else QueryPlanner.plan(request) { add ->
            for (demand in demands) demand.contribute(add)
        }
}
