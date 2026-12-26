/*
 * Validates extraction limits, probe requests, and derived-expression dependencies before
 * provider work begins.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.fact.CheckedExpression
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderProbeCatalog
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.MergeValidationBridge
import io.github.nickji2019.kernelsymbolextractor.api.internal.RequestContractValidator
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.collections.ArrayDeque
import kotlin.collections.ArrayList
import kotlin.collections.LinkedHashSet
import kotlin.collections.List
import kotlin.collections.MutableSet
import kotlin.collections.isNotEmpty
import kotlin.collections.toList

/** Pairs a request fact key with one probe accepted by a provider. */
internal data class RequestedProbe(val key: String, val probe: ProbeSpec)

/**
 * Provides request validation and provider-specific probe expansion for extraction coordinators.
 */
internal object RequestValidator {
    /** Returns an error code when a configured limit is zero or otherwise invalid. */
    fun validateLimits(limits: ExtractionLimits): StableCode? {
        if (limits.maxFacts() < 1 ||
            limits.maxProbesPerFact() < 1 ||
            limits.maxRootArtifacts() < 1 ||
            limits.maxCandidatesPerFact() < 1 ||
            limits.maxProviderObservations() < 1L ||
            limits.maxProviders() < 1 ||
            limits.maxDiagnostics() < 1 ||
            limits.maxBtfTypes() < 1 ||
            limits.maxBtfNestingDepth() < 1 ||
            limits.maxExpressionNodes() < 1 ||
            limits.maxExpressionDepth() < 1 ||
            limits.maxEvidenceDependencies() < 1 ||
            limits.maxArtifactBytes().toBits() <= 0L ||
            limits.maxTotalArtifactBytes().toBits() <= 0L ||
            limits.maxTemporaryBytes().toBits() <= 0L ||
            limits.maxBtfStringBytes().toBits() <= 0L)
            return StableCode("object.limit")
        return null
    }

    /** Validates a request using the supplied limits without a cancellation checkpoint. */
    fun validate(request: ExtractionRequestSet, limits: ExtractionLimits): StableCode? =
        validate(request, limits, null)

    /**
     * Checks request shape and expression limits, using the bridge validator when cancellation
     * checks are enabled.
     */
    fun validate(
        request: ExtractionRequestSet,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint?
    ): StableCode? {
        val contractLimits =
            RequestContractValidator.Limits(
                limits.maxFacts(),
                limits.maxProbesPerFact(),
                limits.maxProviderObservations(),
                limits.maxBtfNestingDepth(),
                limits.maxExpressionNodes(),
                limits.maxExpressionDepth(),
                limits.maxEvidenceDependencies())
        return if (checkpoint == null) RequestContractValidator.validate(request, contractLimits)
        else MergeValidationBridge.validateRequest(request, contractLimits)
    }

    /** Returns the probes accepted by a provider kind without cancellation checks. */
    fun expected(request: ExtractionRequestSet, kind: ProviderKind): List<RequestedProbe> =
        expected(request, kind, null)

    /**
     * Collects probes accepted by a provider kind and checks cancellation while traversing the
     * request.
     */
    fun expected(
        request: ExtractionRequestSet,
        kind: ProviderKind,
        checkpoint: OperationCheckpoint?
    ): List<RequestedProbe> {
        val result = ArrayList<RequestedProbe>()
        for (fact in request.facts()) for (probe in fact.probes()) {
            checkpoint?.check()
            if (ProviderProbeCatalog.accepts(kind, probe))
                result.add(RequestedProbe(fact.key(), probe))
        }
        return result
    }

    /** Returns the unique fact keys referenced by derived expressions in one fact requirement. */
    fun dependencyKeys(fact: FactRequirement, limits: ExtractionLimits): List<String> {
        return dependencyKeys(fact, limits, null)
    }

    /**
     * Collects referenced fact keys from derived expressions while enforcing expression limits and
     * checking cancellation.
     */
    fun dependencyKeys(
        fact: FactRequirement,
        limits: ExtractionLimits,
        checkpoint: OperationCheckpoint?
    ): List<String> {
        val result = LinkedHashSet<String>()
        for (probe in fact.probes()) if (probe is ProbeSpec.DerivedExpression)
            references(probe.expression(), limits, result, checkpoint)
        return result.toList()
    }

    /**
     * Walks a checked expression graph, collecting referenced fact keys and rejecting node-count or
     * depth limit violations.
     */
    private fun references(
        expression: CheckedExpression,
        limits: ExtractionLimits,
        result: MutableSet<String>,
        checkpoint: OperationCheckpoint?
    ): StableCode? {
        /** Tracks one pending checked-expression node and its depth during iterative validation. */
        data class Frame(val expression: CheckedExpression, val depth: Long)

        val pending = ArrayDeque<Frame>()
        val seen = Collections.newSetFromMap(IdentityHashMap<CheckedExpression, Boolean>())
        pending.add(Frame(expression, 1L))
        var nodes = 0L
        while (pending.isNotEmpty()) {
            checkpoint?.check()
            val (node, depth) = pending.removeLast()
            nodes =
                try {
                    Math.addExact(nodes, 1L)
                } catch (_: ArithmeticException) {
                    return StableCode("object.limit")
                }
            if (nodes > limits.maxExpressionNodes().toLong() ||
                depth > limits.maxExpressionDepth().toLong())
                return StableCode("object.limit")
            if (!seen.add(node)) continue
            val childDepth =
                try {
                    Math.addExact(depth, 1L)
                } catch (_: ArithmeticException) {
                    return StableCode("object.limit")
                }
            when (node) {
                is CheckedExpression.Reference -> {
                    result.add(node.key())
                    if (result.size > limits.maxEvidenceDependencies())
                        return StableCode("object.limit")
                }

                is CheckedExpression.Constant -> Unit
                is CheckedExpression.ShiftLeft -> pending.add(Frame(node.value(), childDepth))
                is CheckedExpression.ShiftRight -> pending.add(Frame(node.value(), childDepth))
                is CheckedExpression.Add -> {
                    pending.add(Frame(node.right(), childDepth))
                    pending.add(Frame(node.left(), childDepth))
                }

                is CheckedExpression.Subtract -> {
                    pending.add(Frame(node.right(), childDepth))
                    pending.add(Frame(node.left(), childDepth))
                }

                is CheckedExpression.Multiply -> {
                    pending.add(Frame(node.right(), childDepth))
                    pending.add(Frame(node.left(), childDepth))
                }

                is CheckedExpression.BitAnd -> {
                    pending.add(Frame(node.right(), childDepth))
                    pending.add(Frame(node.left(), childDepth))
                }
            }
        }
        return null
    }
}
