package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.model.CheckedArithmetic
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestValidator

/** Value, conflict, and policy decisions over caller-selected provider observations. */
internal object EvidenceReconciler {
    class LimitExceeded : RuntimeException()

    /** The same type, constraint and verification owner used by the eager reconciler. */
    class ScalarStreamFact(private val requirement: FactRequirement) {
        private val values = LinkedHashSet<FactValue>()
        private val recipes = LinkedHashSet<ProbeSpec>()
        private val reasons = LinkedHashSet<StableCode>()
        private var winner: KernelRecord.CandidateRef? = null

        fun accept(value: FactValue, probe: ProbeSpec, ref: KernelRecord.CandidateRef) {
            if (!matchesType(value, requirement.valueType()))
                reasons += StableCode("fact.type_mismatch")
            else if (!satisfies(value, requirement.constraints()))
                reasons += StableCode("fact.constraint_failed")
            values += value
            recipes += probe
            val previous = winner
            if (previous == null || compare(ref, previous) < 0) winner = ref
        }

        fun finish(ordinal: Int): Pair<List<StableCode>, KernelRecord.FactEnd> {
            val key = requirement.key()
            val errors = reasons.toList()
            if (errors.isNotEmpty()) return errors to KernelRecord.FactEnd.Invalid(
                ordinal, key, errors.size.toLong())
            if (values.isEmpty()) return emptyList<StableCode>() to KernelRecord.FactEnd.Missing(ordinal, key)
            if (values.size > 1) return emptyList<StableCode>() to KernelRecord.FactEnd.Conflict(ordinal, key)
            val level = if (recipes.size > 1) VerificationLevel.SAME_METHOD
                else VerificationLevel.SINGLE_SOURCE
            val satisfied = when (val policy = requirement.verification()) {
                is VerificationPolicy.RequireIndependentFamilies -> policy.minimum() <= 1
                is VerificationPolicy.AllowIndependentRecipes ->
                    policy.family() == EvidenceFamily.TYPE_INFO && recipes.size >= policy.minimum()
            }
            return emptyList<StableCode>() to KernelRecord.FactEnd.Value(
                ordinal, key, requireNotNull(winner), level, satisfied)
        }

        private fun compare(a: KernelRecord.CandidateRef, b: KernelRecord.CandidateRef): Int {
            val source = a.source().sourceOrdinal().compareTo(b.source().sourceOrdinal())
            if (source != 0) return source
            val probe = a.probeOrdinal().compareTo(b.probeOrdinal())
            if (probe != 0) return probe
            return a.candidateOrdinal().compareTo(b.candidateOrdinal())
        }
    }

    private data class Candidate(val value: FactValue, val family: EvidenceFamily,
        val probe: ProbeSpec, val supports: List<SupportObservation>)
    private sealed interface Evaluated {
        data class Value(val value: FactValue) : Evaluated
        data object Missing : Evaluated
        data class Invalid(val code: StableCode) : Evaluated
    }

    fun reconcile(request: ExtractionRequestSet, providers: List<ProviderReport>,
        limits: ExtractionLimits, checkpoint: OperationCheckpoint): Map<String, DerivedFactResult> {
        checkpoint.check()
        val requirements = request.facts().associateBy { it.key() }
        val raw = HashMap<String, MutableList<Candidate>>()
        val invalid = HashMap<String, MutableList<StableCode>>()
        for (provider in providers) {
            val family = ProviderProbeCatalog.family(provider.kind())
            for (source in provider.sources()) for (observation in source.observations()) {
                if (observation !is ProviderObservation.Candidate) continue
                val fact = requirements[observation.factKey()] ?: continue
                if (observation.probe() !in fact.probes() ||
                    !ProviderProbeCatalog.accepts(provider.kind(), observation.probe())) {
                    invalid.getOrPut(fact.key()) { arrayListOf() }.add(StableCode("provider.contract_violation"))
                } else {
                    raw.getOrPut(fact.key()) { arrayListOf() }.add(
                        Candidate(observation.value(), family, observation.probe(), observation.supports()))
                }
            }
        }

        val resolved = HashMap<String, DerivedFactResult>()
        val visiting = HashSet<String>()
        fun resolve(key: String): DerivedFactResult {
            resolved[key]?.let { return it }
            if (!visiting.add(key)) return DerivedFactResult(
                FactResolution.Invalid(listOf(StableCode("dependency.cycle"))), emptyList())
            val fact = requireNotNull(requirements[key])
            val candidates = ArrayList(raw[key].orEmpty())
            val errors = ArrayList(invalid[key].orEmpty())
            val dependencies = RequestValidator.dependencyKeys(fact, limits)
            for (probe in fact.probes()) if (probe is ProbeSpec.DerivedExpression) {
                val evaluated = evaluate(probe.expression(), ::resolve)
                when (evaluated) {
                    is Evaluated.Value -> candidates += Candidate(
                        evaluated.value, EvidenceFamily.DERIVED, probe, emptyList())
                    is Evaluated.Invalid -> errors += evaluated.code
                    Evaluated.Missing -> Unit
                }
            }
            if (candidates.size > limits.maxCandidatesPerFact()) throw LimitExceeded()
            for (candidate in candidates) {
                if (!matchesType(candidate.value, fact.valueType()))
                    errors += StableCode("fact.type_mismatch")
                else if (!satisfies(candidate.value, fact.constraints()))
                    errors += StableCode("fact.constraint_failed")
            }
            val resolution: FactResolution = when {
                errors.isNotEmpty() -> FactResolution.Invalid(errors.distinct())
                candidates.isEmpty() -> FactResolution.Missing()
                else -> {
                    val values = candidates.map { it.value }.distinct()
                    if (values.size > 1) FactResolution.Conflict(values)
                    else {
                        val ordinary = candidates.filter { it.family != EvidenceFamily.DERIVED }
                        val families = ordinary.map { it.family }.distinct()
                        val recipeCounts = families.associateWith { family ->
                            independentRecipes(ordinary.filter { it.family == family })
                        }
                        val level = when {
                            families.size > 1 -> VerificationLevel.CROSS_METHOD
                            recipeCounts.values.any { it > 1 } -> VerificationLevel.SAME_METHOD
                            else -> VerificationLevel.SINGLE_SOURCE
                        }
                        val satisfied = when (val policy = fact.verification()) {
                            is VerificationPolicy.RequireIndependentFamilies ->
                                families.size >= policy.minimum()
                            is VerificationPolicy.AllowIndependentRecipes ->
                                (recipeCounts[policy.family()] ?: 0) >= policy.minimum()
                        }
                        FactResolution.Value(values.single(), level, satisfied)
                    }
                }
            }
            val result = DerivedFactResult(resolution, dependencies)
            visiting.remove(key)
            resolved[key] = result
            return result
        }

        val ordered = LinkedHashMap<String, DerivedFactResult>()
        for (fact in request.facts()) {
            ordered[fact.key()] = resolve(fact.key())
        }
        checkpoint.check()
        return ordered
    }


    private fun independentRecipes(candidates: List<Candidate>): Int {
        val seenProbes = HashSet<ProbeSpec>()
        val sharedSupportChains = HashSet<List<SupportObservation>>()
        var count = 0
        for (candidate in candidates) {
            val supportChain = candidate.supports
            if (!seenProbes.add(candidate.probe)) continue
            if (supportChain.isNotEmpty() && !sharedSupportChains.add(supportChain)) continue
            count++
        }
        return count
    }

    fun matchesType(value: FactValue, type: FactValueType): Boolean =
        FactValueRules.matchesType(value, type)

    fun satisfies(value: FactValue, constraints: List<ValueConstraint>): Boolean =
        FactValueRules.satisfies(value, constraints)

    private fun evaluate(expression: CheckedExpression,
        resolve: (String) -> DerivedFactResult): Evaluated {
        fun value(node: CheckedExpression): Evaluated = when (node) {
            is CheckedExpression.Constant -> Evaluated.Value(node.value())
            is CheckedExpression.Reference -> when (val dependency = resolve(node.key()).resolution()) {
                is FactResolution.Value -> Evaluated.Value(dependency.value())
                is FactResolution.Missing -> Evaluated.Missing
                else -> Evaluated.Invalid(StableCode("derived.dependency_invalid"))
            }
            is CheckedExpression.Add -> binary(value(node.left()), value(node.right()), ::add)
            is CheckedExpression.Subtract -> binary(value(node.left()), value(node.right()), ::subtract)
            is CheckedExpression.Multiply -> binary(value(node.left()), value(node.right()), ::multiply)
            is CheckedExpression.BitAnd -> binary(value(node.left()), value(node.right()), ::bitAnd)
            is CheckedExpression.ShiftLeft -> shift(value(node.value()), node.bits(), true)
            is CheckedExpression.ShiftRight -> shift(value(node.value()), node.bits(), false)
        }
        return value(expression)
    }

    private fun binary(left: Evaluated, right: Evaluated,
        op: (FactValue, FactValue) -> FactValue?): Evaluated = when {
        left is Evaluated.Invalid -> left
        right is Evaluated.Invalid -> right
        left is Evaluated.Missing || right is Evaluated.Missing -> Evaluated.Missing
        else -> op((left as Evaluated.Value).value, (right as Evaluated.Value).value)
            ?.let(Evaluated::Value) ?: Evaluated.Invalid(StableCode("derived.evaluation_failed"))
    }

    private fun add(left: FactValue, right: FactValue): FactValue? = when {
        left is FactValue.UnsignedValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.add(left.value(), right.value())?.let(FactValue::UnsignedValue)
        left is FactValue.SignedValue && right is FactValue.SignedValue ->
            runCatching { FactValue.SignedValue(Math.addExact(left.value(), right.value())) }.getOrNull()
        left is FactValue.AddressValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.add(left.value(), right.value())?.let { FactValue.AddressValue(it, left.addressSpace()) }
        left is FactValue.UnsignedValue && right is FactValue.AddressValue -> add(right, left)
        left is FactValue.OffsetValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.add(left.value(), right.value())?.let { FactValue.OffsetValue(it, left.offsetBase()) }
        left is FactValue.UnsignedValue && right is FactValue.OffsetValue -> add(right, left)
        else -> null
    }

    private fun subtract(left: FactValue, right: FactValue): FactValue? = when {
        left is FactValue.UnsignedValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.subtract(left.value(), right.value())?.let(FactValue::UnsignedValue)
        left is FactValue.SignedValue && right is FactValue.SignedValue ->
            runCatching { FactValue.SignedValue(Math.subtractExact(left.value(), right.value())) }.getOrNull()
        left is FactValue.AddressValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.subtract(left.value(), right.value())?.let { FactValue.AddressValue(it, left.addressSpace()) }
        left is FactValue.OffsetValue && right is FactValue.UnsignedValue ->
            CheckedArithmetic.subtract(left.value(), right.value())?.let { FactValue.OffsetValue(it, left.offsetBase()) }
        left is FactValue.AddressValue && right is FactValue.AddressValue &&
            left.addressSpace() == right.addressSpace() ->
            CheckedArithmetic.subtract(left.value(), right.value())?.let(FactValue::UnsignedValue)
        left is FactValue.OffsetValue && right is FactValue.OffsetValue &&
            left.offsetBase() == right.offsetBase() ->
            CheckedArithmetic.subtract(left.value(), right.value())?.let(FactValue::UnsignedValue)
        else -> null
    }

    private fun multiply(left: FactValue, right: FactValue): FactValue? =
        if (left is FactValue.UnsignedValue && right is FactValue.UnsignedValue)
            CheckedArithmetic.multiply(left.value(), right.value())?.let(FactValue::UnsignedValue)
        else null

    private fun bitAnd(left: FactValue, right: FactValue): FactValue? =
        if (left is FactValue.UnsignedValue && right is FactValue.UnsignedValue)
            FactValue.UnsignedValue(UInt64.fromBits(left.value().toBits() and right.value().toBits()))
        else null

    private fun shift(input: Evaluated, bits: Int, left: Boolean): Evaluated {
        if (input !is Evaluated.Value || input.value !is FactValue.UnsignedValue || bits !in 0..63)
            return if (input is Evaluated.Missing || input is Evaluated.Invalid) input
            else Evaluated.Invalid(StableCode("derived.evaluation_failed"))
        val value = input.value.value().toBits()
        if (!left) return Evaluated.Value(FactValue.UnsignedValue(UInt64.fromBits(value ushr bits)))
        if (bits != 0 && java.lang.Long.compareUnsigned(value, -1L ushr bits) > 0)
            return Evaluated.Invalid(StableCode("derived.evaluation_failed"))
        return Evaluated.Value(FactValue.UnsignedValue(UInt64.fromBits(value shl bits)))
    }
}
