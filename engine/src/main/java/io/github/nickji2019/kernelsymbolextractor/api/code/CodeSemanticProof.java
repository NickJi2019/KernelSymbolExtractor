/*
 * Stores code-analysis status, witnesses, and the obligations used to justify a result.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/**
 * Bounded relation witnesses, separate from coverage and the caller's verification policy.
 *
 * @param status proof status
 * @param reason reason code
 * @param byteOffset proved byte offset
 * @param returnSites return instruction sites
 * @param coverageClosed coverage completeness
 * @param witnesses proof witnesses
 * @param obligations proof obligations
 */
public record CodeSemanticProof(
        Status status,
        StableCode reason,
        Optional<UInt64> byteOffset,
        List<UInt64> returnSites,
        boolean coverageClosed,
        List<Witness> witnesses,
        List<Obligation> obligations) {
    /** Identifies whether a semantic proof obligation was established, disproved, or unresolved. */
    public enum Status {
        /** The semantic proof obligation was established for the analyzed domain. */
        SATISFIED,
        /** The semantic proof obligation was disproved over a closed analyzed domain. */
        REFUTED,
        /** The available analysis could not determine whether the obligation holds. */
        UNKNOWN
    }

    /**
     * Records offset bindings, physical instruction sites, binding sites, and an optional predicate
     * value.
     *
     * @param offsetBindings offset bindings
     * @param physicalSites physical sites
     * @param offsetBindingSites binding sites
     * @param predicateValue predicate value
     */
    public record Witness(
            Map<OffsetVariable, UInt64> offsetBindings,
            List<UInt64> physicalSites,
            Map<OffsetVariable, List<UInt64>> offsetBindingSites,
            Optional<Boolean> predicateValue) {
        /**
         * Creates a witness with bindings and physical sites but no per-binding site map.
         *
         * @param offsetBindings offset bindings
         * @param physicalSites physical sites
         * @param offsetBindingSites binding sites
         */
        public Witness(
                Map<OffsetVariable, UInt64> offsetBindings,
                List<UInt64> physicalSites,
                Map<OffsetVariable, List<UInt64>> offsetBindingSites) {
            this(offsetBindings, physicalSites, offsetBindingSites, Optional.empty());
        }

        /** Requires immutable valid bindings, sites, and predicate evidence. */
        public Witness {
            ModelSupport.require(offsetBindings, "offsetBindings");
            ModelSupport.require(offsetBindingSites, "offsetBindingSites");
            ModelSupport.require(predicateValue, "predicateValue");
            LinkedHashMap<OffsetVariable, UInt64> bindings = new LinkedHashMap<>();
            offsetBindings.forEach(
                    (key, value) ->
                            bindings.put(
                                    ModelSupport.require(key, "variable"),
                                    ModelSupport.require(value, "binding")));
            offsetBindings = Collections.unmodifiableMap(bindings);
            physicalSites = sites(physicalSites);
            if (predicateValue.isEmpty() && bindings.isEmpty()
                    || predicateValue.equals(Optional.of(false)) && !bindings.isEmpty()
                    || bindings.size() > 16
                    || physicalSites.isEmpty()
                    || !offsetBindingSites.keySet().equals(bindings.keySet())) invalid();
            LinkedHashMap<OffsetVariable, List<UInt64>> supports = new LinkedHashMap<>();
            for (var item : offsetBindingSites.entrySet()) {
                List<UInt64> values = sites(item.getValue());
                if (values.isEmpty() || !physicalSites.containsAll(values)) invalid();
                supports.put(item.getKey(), values);
            }
            offsetBindingSites = Collections.unmodifiableMap(supports);
        }
    }

    /**
     * Describes one scoped semantic obligation and whether its analysis domain was closed.
     *
     * @param scope code scope
     * @param kind kind of semantic relation being analyzed
     * @param status proof status
     * @param domainClosed domain completeness
     * @param reason reason code
     */
    public record Obligation(
            CodeScope scope, String kind, Status status, boolean domainClosed, StableCode reason) {
        /** Requires a scope, kind, status, and stable reason when unresolved. */
        public Obligation {
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(kind, "kind");
            ModelSupport.require(status, "status");
            ModelSupport.require(reason, "reason");
            if (status == Status.REFUTED && !domainClosed) invalid();
        }
    }

    /** Stores the proof status, witnesses, and obligations for a code result. */
    public CodeSemanticProof {
        ModelSupport.require(status, "status");
        ModelSupport.require(reason, "reason");
        ModelSupport.require(byteOffset, "byteOffset");
        returnSites = sites(returnSites);
        witnesses = ModelSupport.copyList(witnesses, "witnesses");
        obligations = ModelSupport.copyList(obligations, "obligations");
        if (witnesses.size() > 128
                || obligations.size() > 32
                || status == Status.SATISFIED && witnesses.isEmpty()
                || status == Status.UNKNOWN && !witnesses.isEmpty()
                || status == Status.REFUTED && !coverageClosed
                || status == Status.UNKNOWN && coverageClosed
                || byteOffset.isPresent() && witnesses.isEmpty()
                || coverageClosed && obligations.stream().anyMatch(o -> !o.domainClosed()))
            invalid();
        if (!witnesses.isEmpty()) {
            Optional<Boolean> kind = witnesses.get(0).predicateValue();
            if (witnesses.stream().anyMatch(w -> !w.predicateValue().equals(kind))
                    || status == Status.REFUTED && !kind.equals(Optional.of(false))
                    || status == Status.SATISFIED && kind.equals(Optional.of(false))
                    || kind.isPresent() && byteOffset.isPresent()) invalid();
        }
    }

    /** Copies and validates physical-site addresses while preserving their order. */
    private static List<UInt64> sites(List<UInt64> sites) {
        List<UInt64> copy = ModelSupport.copyList(sites, "sites");
        if (copy.size() > 4096
                || new HashSet<>(copy).size() != copy.size()
                || copy.stream().anyMatch(s -> (s.toBits() & 3) != 0)) invalid();
        return copy;
    }

    /** Throws the standard invalid-proof construction exception. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "codeProof");
    }
}
