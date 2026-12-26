package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Optional;

/** Explanation of an optional output decision, never a probability of correctness. */
public record OutputSelection(boolean autoSelect, String policyId, Thresholds thresholds, Reason reason,
                              List<Group> groups, List<Score> scores, List<Route> routes,
                              List<ExcludedEvidence> excludedEvidence, List<StableCode> blockers,
                              int valueRoutes, int attemptedRoutes) {
    public enum Reason { DISABLED, ORIGINAL_USABLE, CONSISTENT_WITH_GAPS, CONFLICT_SELECTED, NO_CANDIDATE, BLOCKED, INSUFFICIENT_EVIDENCE, TIED }
    public enum RouteKind { VALUE, EXPLAINED_MISSING, NOT_APPLICABLE, OPEN_UNKNOWN, HARD_FAILURE }
    public OutputSelection {
        ModelSupport.require(policyId, "policyId"); ModelSupport.require(thresholds, "thresholds"); ModelSupport.require(reason, "reason");
        groups = ModelSupport.copyList(groups, "groups"); scores = ModelSupport.copyList(scores, "scores");
        routes = ModelSupport.copyList(routes, "routes"); excludedEvidence = ModelSupport.copyList(excludedEvidence, "excludedEvidence");
        blockers = ModelSupport.copyList(blockers, "blockers");
        if (valueRoutes < 0 || attemptedRoutes < valueRoutes) throw new IllegalArgumentException("coverage");
    }
    public record Thresholds(int conflictSupport, int agreementNumerator, int agreementDenominator, int minimumLead, int gapSupport) {}
    /** Exact, reduced, nonnegative fraction; denominator is nonzero. Decimal strings preserve precision. */
    public record Agreement(String numerator, String denominator) {
        public Agreement { ModelSupport.require(numerator, "numerator"); ModelSupport.require(denominator, "denominator"); }
    }
    /** A group containing different values is mixed and supplies no support vote. */
    public record Group(EvidenceFamily family, List<FactValue> values, List<FactEvidence> evidence) {
        public Group { ModelSupport.require(family, "family"); values = ModelSupport.copyList(values, "values"); evidence = ModelSupport.copyList(evidence, "evidence"); }
    }
    public record FamilyAgreement(EvidenceFamily family, int supportGroups, int valueGroups) {}
    public record Score(ValueCandidate<?> candidate, int supportGroups, int opposingGroups, int mixedGroups,
                        Optional<Agreement> agreement, boolean policySatisfied, List<FamilyAgreement> families) {
        public Score { ModelSupport.require(candidate, "candidate"); ModelSupport.require(agreement, "agreement"); families = ModelSupport.copyList(families, "families"); }
    }
    /** One normalized attempted path; the original report retains all duplicate parent attempts. */
    public record Route(FactAttempt attempt, RouteKind kind, StableCode reason) {
        public Route { ModelSupport.require(attempt, "attempt"); ModelSupport.require(kind, "kind"); ModelSupport.require(reason, "reason"); }
    }
    public record ExcludedEvidence(FactEvidence evidence, StableCode reason) {
        public ExcludedEvidence { ModelSupport.require(evidence, "evidence"); ModelSupport.require(reason, "reason"); }
    }
}
