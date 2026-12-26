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

internal data class RequestedProbe(val key: String, val probe: ProbeSpec)

internal object RequestValidator {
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
            limits.maxBtfStringBytes().toBits() <= 0L
        )
            return StableCode("object.limit")
        return null
    }

    fun validate(request: ExtractionRequestSet, limits: ExtractionLimits): StableCode? =
        validate(request, limits, null)

    fun validate(
        request: ExtractionRequestSet, limits: ExtractionLimits,
        checkpoint: OperationCheckpoint?
    ): StableCode? {
        val contractLimits = RequestContractValidator.Limits(
            limits.maxFacts(), limits.maxProbesPerFact(), limits.maxProviderObservations(),
            limits.maxBtfNestingDepth(), limits.maxExpressionNodes(),
            limits.maxExpressionDepth(), limits.maxEvidenceDependencies()
        )
        return if (checkpoint == null) RequestContractValidator.validate(request, contractLimits)
        else MergeValidationBridge.validateRequest(request, contractLimits)
    }

    fun expected(request: ExtractionRequestSet, kind: ProviderKind): List<RequestedProbe> =
        expected(request, kind, null)

    fun expected(
        request: ExtractionRequestSet, kind: ProviderKind,
        checkpoint: OperationCheckpoint?
    ): List<RequestedProbe> {
        val result = ArrayList<RequestedProbe>()
        for (fact in request.facts()) for (probe in fact.probes()) {
            checkpoint?.check()
            if (ProviderProbeCatalog.accepts(kind, probe)) result.add(RequestedProbe(fact.key(), probe))
        }
        return result
    }

    fun dependencyKeys(fact: FactRequirement, limits: ExtractionLimits): List<String> {
        return dependencyKeys(fact, limits, null)
    }

    fun dependencyKeys(
        fact: FactRequirement, limits: ExtractionLimits,
        checkpoint: OperationCheckpoint?
    ): List<String> {
        val result = LinkedHashSet<String>()
        for (probe in fact.probes()) if (probe is ProbeSpec.DerivedExpression)
            references(probe.expression(), limits, result, checkpoint)
        return result.toList()
    }

    private fun references(
        expression: CheckedExpression, limits: ExtractionLimits,
        result: MutableSet<String>, checkpoint: OperationCheckpoint?
    ): StableCode? {
        data class Frame(val expression: CheckedExpression, val depth: Long)

        val pending = ArrayDeque<Frame>()
        val seen = Collections.newSetFromMap(IdentityHashMap<CheckedExpression, Boolean>())
        pending.add(Frame(expression, 1L))
        var nodes = 0L
        while (pending.isNotEmpty()) {
            checkpoint?.check()
            val (node, depth) = pending.removeLast()
            nodes = try {
                Math.addExact(nodes, 1L)
            } catch (_: ArithmeticException) {
                return StableCode("object.limit")
            }
            if (nodes > limits.maxExpressionNodes().toLong() || depth > limits.maxExpressionDepth().toLong())
                return StableCode("object.limit")
            if (!seen.add(node)) continue
            val childDepth = try {
                Math.addExact(depth, 1L)
            } catch (_: ArithmeticException) {
                return StableCode("object.limit")
            }
            when (node) {
                is CheckedExpression.Reference -> {
                    result.add(node.key())
                    if (result.size > limits.maxEvidenceDependencies()) return StableCode("object.limit")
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
