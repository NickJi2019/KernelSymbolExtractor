/*
 * Scores evidence and selects an explainable public fact output.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticProof;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.math.BigInteger;
import java.util.*;

import static io.github.nickji2019.kernelsymbolextractor.api.fact.OutputSelection.*;

/**
 * Pure, opt-in output policy. It never modifies reconciliation or provider evidence.
 *
 * @hidden
 */
public final class OutputSelector {
    private static final String POLICY = "independent-evidence-v1";
    private static final Thresholds THRESHOLDS = new Thresholds(3, 3, 4, 2, 2);

    /** Prevents construction of the static output-selection utility. */
    private OutputSelector() {}

    /** Builds a fact output from raw evidence, optionally applying selection and ranking. */
    public static <T extends FactValue> FactOutput<T> select(
            FactQuery<T> query, FactResult<T> raw, boolean enabled) {
        FactOutputState state = FactOutputState.from(raw.state());
        if (!enabled)
            return new FactOutput<>(
                    raw,
                    state,
                    raw.usable(),
                    raw.usable() ? Optional.of(raw.candidates().get(0)) : Optional.empty(),
                    explanation(
                            enabled,
                            raw.usable() ? Reason.ORIGINAL_USABLE : Reason.DISABLED,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of()));
        List<StableCode> blockers = new ArrayList<>();
        if (raw.state() == FactState.FAILED
                || raw.state() == FactState.INVALID
                || raw.state() == FactState.PARTIAL) blockers.add(code("selection.terminal"));
        if (!raw.recoveredCandidates().isEmpty() || !raw.diagnostics().isEmpty())
            blockers.add(code("selection.damaged"));
        if (!dependenciesClosed(raw.supportingFacts()))
            blockers.add(code("selection.dependency_unproven"));
        if (raw.state() == FactState.CONFLICT && raw.candidates().size() < 2)
            blockers.add(code("selection.dependency_conflict"));

        List<Route> routes = routes(raw);
        for (Route route : routes)
            if (route.kind() == RouteKind.OPEN_UNKNOWN || route.kind() == RouteKind.HARD_FAILURE)
                blockers.add(code("selection.open_route"));
        if (!raw.complete() && !LocalCodeEvidence.qualifiedWithoutCoverage(raw)
                && routes.stream()
                        .noneMatch(
                                r ->
                                        r.kind() == RouteKind.EXPLAINED_MISSING
                                                || r.kind() == RouteKind.NOT_APPLICABLE))
            blockers.add(code("selection.incomplete_unexplained"));
        List<FactEvidence> admitted = new ArrayList<>();
        IdentityHashMap<FactEvidence, LinkedHashSet<FactValue>> values = new IdentityHashMap<>();
        List<ExcludedEvidence> excluded = new ArrayList<>();
        for (ValueCandidate<T> candidate : raw.candidates())
            for (FactEvidence evidence : candidate.evidence()) {
                String rejection = qualify(evidence, raw.complete());
                if (rejection != null) {
                    excluded.add(new ExcludedEvidence(evidence, code(rejection)));
                    blockers.add(code("selection.unqualified_evidence"));
                    continue;
                }
                if (!values.containsKey(evidence)) {
                    values.put(evidence, new LinkedHashSet<>());
                    admitted.add(evidence);
                }
                values.get(evidence).add(candidate.value());
            }
        List<Group> groups = new ArrayList<>();
        for (List<FactEvidence> evidence : EvidenceIndependence.partition(admitted)) {
            LinkedHashSet<FactValue> groupValues = new LinkedHashSet<>();
            evidence.forEach(item -> groupValues.addAll(values.get(item)));
            groups.add(new Group(evidence.get(0).family(), List.copyOf(groupValues), evidence));
        }
        List<Score> scores = new ArrayList<>();
        List<Fraction> fractions = new ArrayList<>();
        for (ValueCandidate<T> candidate : raw.candidates()) {
            int support = 0, opposing = 0, mixed = 0;
            EnumMap<EvidenceFamily, int[]> families = new EnumMap<>(EvidenceFamily.class);
            List<FactEvidence> policyEvidence = new ArrayList<>();
            for (Group group : groups) {
                int[] counts = families.computeIfAbsent(group.family(), ignored -> new int[2]);
                counts[1]++;
                if (group.values().size() > 1) mixed++;
                else if (group.values().get(0).equals(candidate.value())) {
                    support++;
                    counts[0]++;
                    policyEvidence.addAll(group.evidence());
                } else opposing++;
            }
            Fraction agreement = Fraction.ZERO;
            List<FamilyAgreement> familyScores = new ArrayList<>();
            for (var family : families.entrySet()) {
                int[] counts = family.getValue();
                agreement = agreement.add(new Fraction(counts[0], counts[1]));
                familyScores.add(new FamilyAgreement(family.getKey(), counts[0], counts[1]));
            }
            if (!families.isEmpty()) agreement = agreement.divide(families.size());
            fractions.add(agreement);
            scores.add(
                    new Score(
                            candidate,
                            support,
                            opposing,
                            mixed,
                            families.isEmpty() ? Optional.empty() : Optional.of(agreement.dto()),
                            !policyEvidence.isEmpty()
                                    && EvidenceIndependence.satisfies(query, policyEvidence),
                            familyScores));
        }
        List<StableCode> uniqueBlockers = List.copyOf(new LinkedHashSet<>(blockers));
        Reason reason;
        ValueCandidate<T> selected = null;
        if (raw.usable()) {
            selected = raw.candidates().get(0);
            reason = Reason.ORIGINAL_USABLE;
        } else if (!uniqueBlockers.isEmpty()) reason = Reason.BLOCKED;
        else if (scores.isEmpty()) reason = Reason.NO_CANDIDATE;
        else if (raw.state() == FactState.VALUE) {
            Score score = scores.get(0);
            if (score.supportGroups() >= THRESHOLDS.gapSupport()
                    && score.policySatisfied()
                    && !raw.complete()
                    && routes.stream()
                            .anyMatch(
                                    r ->
                                            r.kind() == RouteKind.EXPLAINED_MISSING
                                                    || r.kind() == RouteKind.NOT_APPLICABLE)) {
                selected = raw.candidates().get(0);
                reason = Reason.CONSISTENT_WITH_GAPS;
            } else reason = Reason.INSUFFICIENT_EVIDENCE;
        } else {
            int leader = 0;
            boolean tied = false;
            for (int i = 1; i < scores.size(); i++) {
                int comparison = fractions.get(i).compareTo(fractions.get(leader));
                if (comparison > 0) {
                    leader = i;
                    tied = false;
                } else if (comparison == 0) tied = true;
            }
            Score score = scores.get(leader);
            if (tied) reason = Reason.TIED;
            else if (score.supportGroups() >= THRESHOLDS.conflictSupport()
                    && score.supportGroups() - score.opposingGroups() - score.mixedGroups()
                            >= THRESHOLDS.minimumLead()
                    && fractions
                                    .get(leader)
                                    .compareTo(
                                            new Fraction(
                                                    THRESHOLDS.agreementNumerator(),
                                                    THRESHOLDS.agreementDenominator()))
                            >= 0
                    && score.policySatisfied()) {
                selected = raw.candidates().get(leader);
                state = FactOutputState.CONFLICT_WITH_USABLE_VALUE;
                reason = Reason.CONFLICT_SELECTED;
            } else reason = Reason.INSUFFICIENT_EVIDENCE;
        }
        return new FactOutput<>(
                raw,
                state,
                selected != null,
                Optional.ofNullable(selected),
                explanation(true, reason, groups, scores, routes, excluded, uniqueBlockers));
    }

    /**
     * Builds the selection explanation from computed evidence groups, scores, routes, exclusions,
     * and blockers.
     */
    private static OutputSelection explanation(
            boolean enabled,
            Reason reason,
            List<Group> groups,
            List<Score> scores,
            List<Route> routes,
            List<ExcludedEvidence> excluded,
            List<StableCode> blockers) {
        int values = (int) routes.stream().filter(r -> r.kind() == RouteKind.VALUE).count();
        int attempted =
                (int) routes.stream().filter(r -> r.kind() != RouteKind.NOT_APPLICABLE).count();
        return new OutputSelection(
                enabled,
                POLICY,
                THRESHOLDS,
                reason,
                groups,
                scores,
                routes,
                excluded,
                blockers,
                values,
                attempted);
    }

    /** Determines whether one evidence item qualifies for candidate scoring. */
    private static String qualify(FactEvidence evidence, boolean complete) {
        if (!(evidence instanceof CandidateEvidence candidate)
                || evidence.source().state() != SourceState.READY
                || evidence.source().providerAttempt().terminal()
                        != ProviderTerminalState.COMPLETED) return "selection.evidence_not_ready";
        if (candidate.codeRule().isPresent()) {
            CodeRuleObservation observation = candidate.codeRule().get();
            if ((!observation.complete() && !LocalCodeEvidence.qualified(candidate))
                    || observation.terminal() != CodeRuleObservation.Terminal.MATCH
                    || !dependenciesClosed(observation.dependencies()))
                return "selection.proof_not_closed";
        } else if (!complete) return "selection.local_coverage_unproven";
        return null;
    }

    /** Checks that every supporting fact dependency has a closed result. */
    private static boolean dependenciesClosed(List<SupportingFact<?>> supports) {
        Set<FactResult<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<SupportingFact<?>> pending = new ArrayDeque<>(supports);
        while (!pending.isEmpty()) {
            SupportingFact<?> support = pending.pop();
            FactResult<?> result = support.result();
            if (!visited.add(result)) continue;
            if (!result.complete()
                    || !result.recoveredCandidates().isEmpty()
                    || !result.diagnostics().isEmpty()) return false;
            if (!result.usable()
                    && !(support.query() instanceof FactQuery.SymbolLookup
                            && result.state() == FactState.NO_CANDIDATE)) return false;
            pending.addAll(result.supportingFacts());
        }
        return true;
    }

    /** Returns the code-rule observation attached to a fact attempt, if present. */
    private static Optional<CodeRuleObservation> observation(FactAttempt attempt) {
        return attempt instanceof FactAttempt.FromSource source
                ? source.codeRule()
                : attempt instanceof FactAttempt.FromProvider provider
                        ? provider.codeRule()
                        : Optional.empty();
    }

    /** Classifies attempts in a raw result into output-selection routes. */
    private static List<Route> routes(FactResult<?> raw) {
        List<Route> result = new ArrayList<>();
        for (FactAttempt attempt : raw.attempts()) {
            Route route = classify(attempt, raw);
            int duplicate = -1;
            for (int i = 0; i < result.size(); i++)
                if (sameRoute(attempt, result.get(i).attempt())) {
                    duplicate = i;
                    break;
                }
            if (duplicate < 0) result.add(route);
            else if (severity(route.kind()) > severity(result.get(duplicate).kind()))
                result.set(duplicate, route);
        }
        return List.copyOf(result);
    }

    /** Returns the relative severity used to rank route kinds. */
    private static int severity(RouteKind kind) {
        return switch (kind) {
            case NOT_APPLICABLE -> 0;
            case EXPLAINED_MISSING -> 1;
            case VALUE -> 2;
            case OPEN_UNKNOWN -> 3;
            case HARD_FAILURE -> 4;
        };
    }

    /** Checks whether two attempts describe the same route. */
    private static boolean sameRoute(FactAttempt a, FactAttempt b) {
        if (a == b) return true;
        var oa = observation(a);
        var ob = observation(b);
        if (oa.isPresent() && ob.isPresent()) {
            var left = oa.get();
            var right = ob.get();
            if (!left.rule().target().equals(right.rule().target())
                    || !left.rule().pattern().equals(right.rule().pattern())) return false;
            if (left.mapping().isPresent() && right.mapping().isPresent())
                return left.mapping().get().resourceOrigin().root()
                                == right.mapping().get().resourceOrigin().root()
                        && left.mapping().equals(right.mapping());
            return left.terminal() == CodeRuleObservation.Terminal.NO_INPUT
                    && right.terminal() == CodeRuleObservation.Terminal.NO_INPUT;
        }
        if (a instanceof FactAttempt.FromSource x && b instanceof FactAttempt.FromSource y)
            return x.source() == y.source();
        if (a instanceof FactAttempt.FromProvider x && b instanceof FactAttempt.FromProvider y)
            return x.provider() == y.provider();
        return a instanceof FactAttempt.NoInput && b instanceof FactAttempt.NoInput;
    }

    /** Classifies one attempt using its state and the raw fact result. */
    private static Route classify(FactAttempt attempt, FactResult<?> raw) {
        var code = observation(attempt);
        if (code.isPresent()) {
            var observation = code.get();
            if (observation.terminal() == CodeRuleObservation.Terminal.NO_INPUT
                    || observation.terminal() == CodeRuleObservation.Terminal.UNSUPPORTED)
                return route(attempt, RouteKind.NOT_APPLICABLE, "selection.not_applicable");
            if (observation.terminal() == CodeRuleObservation.Terminal.FAILED
                    || !dependenciesClosed(observation.dependencies()))
                return route(
                        attempt, RouteKind.HARD_FAILURE, "selection.dependency_or_decoder_failure");
            if (LocalCodeEvidence.qualified(observation))
                return route(attempt, RouteKind.VALUE, "selection.local_support");
            if (observation.complete()) {
                if (observation.terminal() == CodeRuleObservation.Terminal.NO_MATCH)
                    return route(attempt, RouteKind.EXPLAINED_MISSING, "selection.closed_no_match");
                if (observation.terminal() == CodeRuleObservation.Terminal.MATCH)
                    return route(attempt, RouteKind.VALUE, "selection.observed");
            }
            if (observation.terminal() == CodeRuleObservation.Terminal.INCOMPLETE
                    && LocalCodeEvidence.qualifiedWithoutCoverage(raw))
                return route(attempt, RouteKind.EXPLAINED_MISSING, "selection.local_search_incomplete");
            if (missingScopeOnly(observation))
                return route(attempt, RouteKind.EXPLAINED_MISSING, "selection.symbol_absent");
            return route(attempt, RouteKind.OPEN_UNKNOWN, "selection.proof_open");
        }
        if (attempt instanceof FactAttempt.NoInput || attempt.state() == FactAttempt.State.NO_INPUT)
            return route(attempt, RouteKind.NOT_APPLICABLE, "selection.no_input");
        ProviderAttempt provider =
                attempt instanceof FactAttempt.FromSource source
                        ? source.source().providerAttempt()
                        : ((FactAttempt.FromProvider) attempt).provider();
        if (provider.terminal() == ProviderTerminalState.FAILED
                || attempt.state() == FactAttempt.State.FAILED)
            return route(attempt, RouteKind.HARD_FAILURE, "selection.provider_failed");
        if (attempt instanceof FactAttempt.FromProvider
                && provider.terminal() == ProviderTerminalState.NOT_APPLICABLE)
            return route(attempt, RouteKind.NOT_APPLICABLE, "selection.not_applicable");
        if (attempt instanceof FactAttempt.FromSource source
                && source.source().state() != SourceState.READY) {
            // Only explicit metadata absence is an abstention; all other unreadable states remain
            // open.
            if (source.source().state() == SourceState.BTF_ABSENT
                            && source.source().reason().value().equals("btf.no_table")
                    || source.source().state() == SourceState.SYMBOL_ABSENT
                            && source.source().reason().value().equals("symbol.no_table"))
                return route(attempt, RouteKind.EXPLAINED_MISSING, "selection.metadata_absent");
            if (Set.of(
                            SourceState.READ_FAILED,
                            SourceState.DENIED,
                            SourceState.SOURCE_CORRUPT,
                            SourceState.BTF_CORRUPT,
                            SourceState.PARTIAL,
                            SourceState.BTF_AMBIGUOUS,
                            SourceState.SYMBOL_AMBIGUOUS,
                            SourceState.TARGET_MISMATCH)
                    .contains(source.source().state()))
                return route(attempt, RouteKind.HARD_FAILURE, "selection.source_failed");
            return route(attempt, RouteKind.OPEN_UNKNOWN, "selection.source_not_ready");
        }
        if (raw.complete() && attempt.state() == FactAttempt.State.CANDIDATE)
            return route(attempt, RouteKind.VALUE, "selection.observed");
        if (raw.complete() && attempt.state() == FactAttempt.State.MISS)
            return route(attempt, RouteKind.EXPLAINED_MISSING, "selection.closed_no_match");
        return route(attempt, RouteKind.OPEN_UNKNOWN, "selection.coverage_unproven");
    }

    /** Checks whether a code-rule observation failed only because scope was missing. */
    private static boolean missingScopeOnly(CodeRuleObservation observation) {
        // Never salvage an incomplete value proof. Whole missing scopes have no evaluated
        // instructions.
        if (!observation.instructions().isEmpty() || observation.semanticProof().isEmpty())
            return false;
        var proof = observation.semanticProof().get();
        if (!proof.witnesses().isEmpty()
                || proof.obligations().isEmpty()
                || !proof.reason().value().equals("code.symbol_dependency_unavailable"))
            return false;
        for (var obligation : proof.obligations()) {
            if (obligation.domainClosed()
                    || obligation.status() != CodeSemanticProof.Status.UNKNOWN) return false;
            boolean missing =
                    observation.dependencies().stream()
                            .anyMatch(
                                    s ->
                                            s.query() instanceof FactQuery.SymbolLookup query
                                                    && query.symbolName()
                                                            .equals(obligation.scope().function())
                                                    && query.addressSpace()
                                                            == AddressSpace.TEXT_RELATIVE
                                                    && s.result().complete()
                                                    && s.result().state() == FactState.NO_CANDIDATE
                                                    && s.result().candidates().isEmpty());
            if (!missing) return false;
        }
        return true;
    }

    /** Builds a route record for an attempt and a classification reason. */
    private static Route route(FactAttempt attempt, RouteKind kind, String reason) {
        return new Route(attempt, kind, code(reason));
    }

    /** Creates a stable code for an output-selection reason. */
    private static StableCode code(String value) {
        return new StableCode(value);
    }

    /** Represents an exact rational score for comparing agreement ratios. */
    private record Fraction(BigInteger numerator, BigInteger denominator)
            implements Comparable<Fraction> {
        static final Fraction ZERO = new Fraction(0, 1);

        /** Creates a rational score from an integer numerator and denominator. */
        Fraction(long numerator, long denominator) {
            this(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator));
        }

        /** Requires a positive denominator and normalizes the fraction. */
        Fraction {
            BigInteger gcd = numerator.gcd(denominator);
            numerator = numerator.divide(gcd);
            denominator = denominator.divide(gcd);
        }

        /** Adds two rational scores without losing precision. */
        Fraction add(Fraction other) {
            return new Fraction(
                    numerator
                            .multiply(other.denominator)
                            .add(other.numerator.multiply(denominator)),
                    denominator.multiply(other.denominator));
        }

        /** Divides a rational score by a positive group count. */
        Fraction divide(int count) {
            return new Fraction(numerator, denominator.multiply(BigInteger.valueOf(count)));
        }

        /** Compares rational scores by cross multiplication. */
        public int compareTo(Fraction other) {
            return numerator
                    .multiply(other.denominator)
                    .compareTo(other.numerator.multiply(denominator));
        }

        /** Converts the exact ratio to the public agreement summary. */
        Agreement dto() {
            return new Agreement(numerator.toString(), denominator.toString());
        }
    }
}
