package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticProof;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.*;

/** Shared qualification of completed local relations, independently of search coverage. @hidden */
public final class LocalCodeEvidence {
    private LocalCodeEvidence() {}

    public static boolean qualified(CodeRuleObservation observation) {
        return observation.terminal() == CodeRuleObservation.Terminal.MATCH
                && dependenciesReady(observation.dependencies())
                && observation.semanticProof().filter(proof ->
                        proof.status() == CodeSemanticProof.Status.SATISFIED
                        && !proof.witnesses().isEmpty()
                        && proof.obligations().stream().anyMatch(obligation ->
                            obligation.kind().equals("LocalSupport")
                            && obligation.status() == CodeSemanticProof.Status.SATISFIED
                            && obligation.domainClosed())).isPresent();
    }

    public static boolean qualified(FactEvidence evidence) {
        return evidence instanceof CandidateEvidence candidate
                && candidate.source().state() == SourceState.READY
                && candidate.source().providerAttempt().terminal() == ProviderTerminalState.COMPLETED
                && candidate.codeSelection().isPresent()
                && candidate.codeRule().filter(LocalCodeEvidence::qualified).isPresent();
    }

    public static boolean qualifiedWithoutCoverage(FactResult<?> result) {
        return result.recoveredCandidates().isEmpty() && result.diagnostics().isEmpty()
                && dependenciesReady(result.supportingFacts())
                && !result.candidates().isEmpty()
                && result.candidates().stream().allMatch(candidate -> !candidate.evidence().isEmpty()
                        && candidate.evidence().stream().allMatch(LocalCodeEvidence::qualified))
                && result.attempts().stream().allMatch(attempt -> {
                    if (attempt.state() == FactAttempt.State.FAILED) return false;
                    var observation = attempt instanceof FactAttempt.FromSource source ? source.codeRule()
                            : attempt instanceof FactAttempt.FromProvider provider ? provider.codeRule()
                            : Optional.<CodeRuleObservation>empty();
                    return observation.isPresent() && dependenciesReady(observation.get().dependencies())
                            && (qualified(observation.get()) || observation.get().complete()
                                || observation.get().terminal() == CodeRuleObservation.Terminal.INCOMPLETE
                                || observation.get().terminal() == CodeRuleObservation.Terminal.NO_INPUT
                                || observation.get().terminal() == CodeRuleObservation.Terminal.UNSUPPORTED);
                });
    }

    public static boolean dependenciesReady(List<SupportingFact<?>> supports) {
        Set<FactResult<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<SupportingFact<?>> pending = new ArrayDeque<>(supports);
        while (!pending.isEmpty()) {
            var support = pending.removeFirst();
            var result = support.result();
            if (!seen.add(result)) continue;
            if (!result.complete() || !result.diagnostics().isEmpty()
                    || !result.recoveredCandidates().isEmpty()) return false;
            if (!result.usable() && !(support.query() instanceof FactQuery.SymbolLookup
                    && result.state() == FactState.NO_CANDIDATE)) return false;
            pending.addAll(result.supportingFacts());
        }
        return true;
    }
}
