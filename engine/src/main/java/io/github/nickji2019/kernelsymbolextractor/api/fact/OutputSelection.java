/*
 * Explains how fact evidence was scored and which output route was selected.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;
import java.util.Optional;

/**
 * Explanation of an optional output decision, never a probability of correctness.
 *
 * @param autoSelect whether automatic candidate selection is enabled
 * @param policyId selection policy identifier
 * @param thresholds selection thresholds
 * @param reason selection reason
 * @param groups evidence groups
 * @param scores candidate scores
 * @param routes classified query-attempt routes
 * @param excludedEvidence evidence excluded from selection
 * @param blockers selection blockers
 * @param valueRoutes routes that produced a value
 * @param attemptedRoutes routes attempted
 */
public record OutputSelection(
        boolean autoSelect,
        String policyId,
        Thresholds thresholds,
        Reason reason,
        List<Group> groups,
        List<Score> scores,
        List<Route> routes,
        List<ExcludedEvidence> excludedEvidence,
        List<StableCode> blockers,
        int valueRoutes,
        int attemptedRoutes) {
    /** Names the reasons an output selection may have its result. */
    public enum Reason {
        /** Automatic selection was disabled, so no candidate was chosen. */
        DISABLED,
        /** An already usable result was retained without automatic selection. */
        ORIGINAL_USABLE,
        /** A candidate was selected despite gaps in attempted evidence routes. */
        CONSISTENT_WITH_GAPS,
        /** A conflicting candidate was selected under the configured support policy. */
        CONFLICT_SELECTED,
        /** No candidate was available to select. */
        NO_CANDIDATE,
        /** One or more blockers prevented candidate selection. */
        BLOCKED,
        /** Available evidence did not meet the configured selection threshold. */
        INSUFFICIENT_EVIDENCE,
        /** The leading candidates tied under the selection policy. */
        TIED
    }

    /** Names the evidence routes classified during output selection. */
    public enum RouteKind {
        /** The route produced a candidate value. */
        VALUE,
        /** The route ended without a value for an explicitly explained reason. */
        EXPLAINED_MISSING,
        /** The route does not apply to the requested query. */
        NOT_APPLICABLE,
        /** The route outcome remains open or unknown. */
        OPEN_UNKNOWN,
        /** The route ended with a hard failure. */
        HARD_FAILURE
    }

    /**
     * Validates and stores selection status, thresholds, scores, routes, exclusions, and blockers.
     */
    public OutputSelection {
        ModelSupport.require(policyId, "policyId");
        ModelSupport.require(thresholds, "thresholds");
        ModelSupport.require(reason, "reason");
        groups = ModelSupport.copyList(groups, "groups");
        scores = ModelSupport.copyList(scores, "scores");
        routes = ModelSupport.copyList(routes, "routes");
        excludedEvidence = ModelSupport.copyList(excludedEvidence, "excludedEvidence");
        blockers = ModelSupport.copyList(blockers, "blockers");
        if (valueRoutes < 0 || attemptedRoutes < valueRoutes)
            throw new IllegalArgumentException("coverage");
    }

    /**
     * Stores the numeric thresholds used when ranking candidate values.
     *
     * @param conflictSupport support group count for conflict detection
     * @param agreementNumerator agreement threshold numerator
     * @param agreementDenominator agreement threshold denominator
     * @param minimumLead minimum support lead
     * @param gapSupport support gap threshold
     */
    public record Thresholds(
            int conflictSupport,
            int agreementNumerator,
            int agreementDenominator,
            int minimumLead,
            int gapSupport) {}

    /**
     * Represents an agreement ratio without losing precision.
     *
     * @param numerator agreement numerator
     * @param denominator agreement denominator
     */
    public record Agreement(String numerator, String denominator) {
        /** Summarizes agreement among independent evidence groups. */
        public Agreement {
            ModelSupport.require(numerator, "numerator");
            ModelSupport.require(denominator, "denominator");
        }
    }

    /**
     * A group containing different values is mixed and supplies no support vote.
     *
     * @param family evidence family
     * @param values represented values
     * @param evidence evidence items
     */
    public record Group(
            EvidenceFamily family, List<FactValue> values, List<FactEvidence> evidence) {
        /** Groups evidence that supports a common candidate value. */
        public Group {
            ModelSupport.require(family, "family");
            values = ModelSupport.copyList(values, "values");
            evidence = ModelSupport.copyList(evidence, "evidence");
        }
    }

    /**
     * Summarizes support and value agreement for one evidence family.
     *
     * @param family evidence family
     * @param supportGroups supporting group count
     * @param valueGroups group count containing values
     */
    public record FamilyAgreement(EvidenceFamily family, int supportGroups, int valueGroups) {}

    /**
     * Stores a candidate's support counts, agreement, policy result, and per-family summary.
     *
     * @param candidate value candidate
     * @param supportGroups supporting group count
     * @param opposingGroups opposing group count
     * @param mixedGroups mixed support group count
     * @param agreement agreement ratio, if available
     * @param policySatisfied whether the policy is satisfied
     * @param families per-family agreement counts
     */
    public record Score(
            ValueCandidate<?> candidate,
            int supportGroups,
            int opposingGroups,
            int mixedGroups,
            Optional<Agreement> agreement,
            boolean policySatisfied,
            List<FamilyAgreement> families) {
        /** Validates and copies the candidate score's evidence-family details. */
        public Score {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(agreement, "agreement");
            families = ModelSupport.copyList(families, "families");
        }
    }

    /**
     * One normalized attempted path; the original report retains all duplicate parent attempts.
     *
     * @param attempt fact attempt
     * @param kind route classification
     * @param reason reason code
     */
    public record Route(FactAttempt attempt, RouteKind kind, StableCode reason) {
        /** Describes how an individual fact attempt was classified for selection. */
        public Route {
            ModelSupport.require(attempt, "attempt");
            ModelSupport.require(kind, "kind");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Pairs evidence excluded from scoring with its stable reason.
     *
     * @param evidence evidence items
     * @param reason reason code
     */
    public record ExcludedEvidence(FactEvidence evidence, StableCode reason) {
        /** Requires non-null evidence and exclusion reason. */
        public ExcludedEvidence {
            ModelSupport.require(evidence, "evidence");
            ModelSupport.require(reason, "reason");
        }
    }
}
