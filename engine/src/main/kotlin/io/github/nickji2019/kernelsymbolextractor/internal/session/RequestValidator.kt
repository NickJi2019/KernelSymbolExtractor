package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.internal.RequestContractValidator
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import java.util.Collections
import java.util.IdentityHashMap

internal data class RequestedProbe(val key: String, val probe: ProbeSpec)

internal object RequestValidator {
    fun validateLimits(limits: ExtractionLimits): StableCode? {
        if (limits.maxFacts() !in 1..1_048_576 ||
            limits.maxProbesPerFact() !in 1..1_048_576 ||
            limits.maxRootArtifacts() !in 1..1_048_576 ||
            limits.maxCandidatesPerFact() !in 1..1_048_576 ||
            limits.maxProviderObservations() !in 1..1_048_576 ||
            limits.maxProviders() !in 1..1_048_576 ||
            limits.maxDiagnostics() !in 1..1_048_576 ||
            limits.maxBtfTypes() !in 1..1_048_576 ||
            limits.maxBtfNestingDepth() !in 1..64 ||
            limits.maxExpressionNodes() !in 1..1_048_576 ||
            limits.maxExpressionDepth() !in 1..64 ||
            limits.maxEvidenceDependencies() !in 1..1_048_576 ||
            limits.maxArtifactBytes().toBits() <= 0L ||
            limits.maxTotalArtifactBytes().toBits() <= 0L ||
            limits.maxTemporaryBytes().toBits() <= 0L ||
            limits.maxBtfStringBytes().toBits() <= 0L)
            return StableCode("object.limit")
        return null
    }

    fun validate(request: ExtractionRequestSet, limits: ExtractionLimits): StableCode? =
        RequestContractValidator.validate(
            request,
            RequestContractValidator.Limits(
                limits.maxFacts(), limits.maxProbesPerFact(), limits.maxProviderObservations(),
                limits.maxBtfNestingDepth(), limits.maxExpressionNodes(),
                limits.maxExpressionDepth(), limits.maxEvidenceDependencies()))

    fun expected(request: ExtractionRequestSet, kind: ProviderKind): List<RequestedProbe> =
        request.facts().flatMap { fact ->
            fact.probes().filter { probe ->
ProviderProbeCatalog.accepts(kind, probe)
            }.map { RequestedProbe(fact.key(), it) }
        }

    fun dependencyKeys(fact: FactRequirement, limits: ExtractionLimits): List<String> {
        val result = LinkedHashSet<String>()
        for (probe in fact.probes()) if (probe is ProbeSpec.DerivedExpression)
            references(probe.expression(), limits, result)
        return result.toList()
    }

    private fun references(expression: CheckedExpression, limits: ExtractionLimits,
        result: MutableSet<String>): StableCode? {
        data class Frame(val expression: CheckedExpression, val depth: Int)
        val pending = ArrayDeque<Frame>()
        val seen = Collections.newSetFromMap(IdentityHashMap<CheckedExpression, Boolean>())
        pending.add(Frame(expression, 1))
        var nodes = 0
        while (pending.isNotEmpty()) {
            val (node, depth) = pending.removeLast()
            if (++nodes > limits.maxExpressionNodes() || depth > limits.maxExpressionDepth())
                return StableCode("object.limit")
            if (!seen.add(node)) continue
            when (node) {
                is CheckedExpression.Reference -> {
                    result.add(node.key())
                    if (result.size > limits.maxEvidenceDependencies()) return StableCode("object.limit")
                }
                is CheckedExpression.Constant -> Unit
                is CheckedExpression.ShiftLeft -> pending.add(Frame(node.value(), depth + 1))
                is CheckedExpression.ShiftRight -> pending.add(Frame(node.value(), depth + 1))
                is CheckedExpression.Add -> {
                    pending.add(Frame(node.right(), depth + 1))
                    pending.add(Frame(node.left(), depth + 1))
                }
                is CheckedExpression.Subtract -> {
                    pending.add(Frame(node.right(), depth + 1))
                    pending.add(Frame(node.left(), depth + 1))
                }
                is CheckedExpression.Multiply -> {
                    pending.add(Frame(node.right(), depth + 1))
                    pending.add(Frame(node.left(), depth + 1))
                }
                is CheckedExpression.BitAnd -> {
                    pending.add(Frame(node.right(), depth + 1))
                    pending.add(Frame(node.left(), depth + 1))
                }
            }
        }
        return null
    }
}
