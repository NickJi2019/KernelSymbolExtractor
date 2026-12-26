/*
 * Merges provider reports while preserving fact, support, attempt, and source provenance.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.*;
import java.util.stream.Collectors;

/** The immutable report produced by merge and append operations. */
public final class CombinedFactReport implements FactReport {
    private final AnalysisRequest request;
    private final ExtractorBuildIdentity producer;
    private final Map<FactQuery<?>, FactResult<? extends FactValue>> facts;
    private final List<ProviderAttempt> attempts;
    private final List<SourceAttempt> sources;

    /**
     * Constructs a combined report from validated report components for the same request and
     * producer.
     */
    CombinedFactReport(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            Map<FactQuery<?>, FactResult<? extends FactValue>> facts,
            List<ProviderAttempt> attempts,
            List<SourceAttempt> sources) {
        this.request = ModelSupport.require(request, "request");
        this.producer = ModelSupport.require(producer, "producer");
        this.facts = Collections.unmodifiableMap(new LinkedHashMap<>(facts));
        FactGraph.validateQueryResults(this.facts);
        FactGraph.Ledger ledger = FactGraph.close(this.facts.values(), attempts, sources);
        SupportingFact.validateAcyclicResults(this.facts.values());
        this.attempts = ledger.attempts();
        this.sources = ledger.sources();
        if (this.facts.size() != request.queries().size()) invalid("facts");
        for (FactQuery<?> query : request.queries())
            if (!this.facts.containsKey(query)) invalid("facts");
        for (SourceAttempt source : this.sources)
            if (!containsIdentity(this.attempts, source.providerAttempt())) invalid("sources");
    }

    /**
     * Merges provider reports into one report for the request and producer.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param producer producer build identity
     * @param reports provider reports
     * @return combined report for the request and provider reports
     */
    public static CombinedFactReport merge(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            List<? extends FactReport> reports) {
        ModelSupport.require(request, "request");
        ModelSupport.require(producer, "producer");
        List<FactReport> checked = ModelSupport.copyList(reports, "reports");
        List<ProviderAttempt> attempts = new ArrayList<>();
        List<SourceAttempt> sources = new ArrayList<>();
        for (FactReport report : checked) {
            if (!request.equals(report.request()) || !producer.equals(report.producer()))
                invalid("reports");
            if (report instanceof ProviderFactReport provider) {
                attempts.addAll(provider.primaryAttempts());
                sources.addAll(provider.primarySources());
            } else {
                attempts.addAll(report.attempts());
                sources.addAll(report.sources());
            }
        }
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> facts = new LinkedHashMap<>();
        for (FactQuery<?> query : request.queries()) facts.put(query, mergeOne(query, checked));
        return new CombinedFactReport(request, producer, facts, attempts, sources);
    }

    /**
     * Appends one provider report to a previously combined report.
     *
     * @param previous previous combined report
     * @param next provider report
     * @return combined report including the next provider report
     */
    public static CombinedFactReport append(CombinedFactReport previous, ProviderFactReport next) {
        ModelSupport.require(previous, "previous");
        ModelSupport.require(next, "next");
        return merge(previous.request(), previous.producer(), List.of(previous, next));
    }

    /** Merges the results for one query across all participating reports. */
    private static FactResult<? extends FactValue> mergeOne(
            FactQuery<?> query, List<FactReport> reports) {
        LinkedHashMap<FactValue, List<FactEvidence>> grouped = new LinkedHashMap<>();
        List<FactAttempt> attempts = new ArrayList<>();
        LinkedHashSet<StableCode> diagnostics = new LinkedHashSet<>();
        List<FactResult<? extends FactValue>> participating = new ArrayList<>();
        List<FactResult<? extends FactValue>> supportingInputs = new ArrayList<>();
        List<RecoveredCandidate<?>> recovered = new ArrayList<>();
        boolean complete = true;
        boolean anyApplicable = false;
        for (FactReport report : reports) {
            FactResult<?> result = report.result(castQuery(query));
            supportingInputs.add(result);
            if (!applies(result)) {
                attempts.addAll(result.attempts());
                continue;
            }
            anyApplicable = true;
            participating.add(result);
            complete &= result.complete();
            diagnostics.addAll(result.diagnostics());
            attempts.addAll(result.attempts());
            recovered.addAll(result.recoveredCandidates());
            for (ValueCandidate<?> candidate : result.candidates())
                grouped.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>())
                        .addAll(candidate.evidence());
        }
        if (!anyApplicable) {
            complete = false;
            if (attempts.isEmpty())
                attempts.add(new FactAttempt.NoInput(query, new StableCode("analysis.no_input")));
        }
        boolean hasAuthoritativeCandidate =
                participating.stream()
                        .flatMap(result -> result.candidates().stream())
                        .flatMap(candidate -> candidate.evidence().stream())
                        .anyMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY);
        if (hasAuthoritativeCandidate) {
            grouped.clear();
            for (FactResult<? extends FactValue> result : participating)
                for (ValueCandidate<?> candidate : result.candidates()) {
                    List<FactEvidence> authoritative =
                            candidate.evidence().stream()
                                    .filter(
                                            evidence ->
                                                    evidence instanceof CandidateEvidence
                                                            && evidence.source().state()
                                                                    == SourceState.READY)
                                    .collect(Collectors.toList());
                    if (!authoritative.isEmpty())
                        grouped.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>())
                                .addAll(authoritative);
                }
        } else if (participating.stream().anyMatch(result -> result.state() == FactState.PARTIAL)) {
            grouped.clear();
        }
        if (hasAuthoritativeCandidate) {
            complete = true;
            for (FactResult<? extends FactValue> result : participating)
                if (result.state() != FactState.PARTIAL) complete &= result.complete();
            diagnostics.clear();
            for (FactResult<? extends FactValue> result : participating)
                if (result.state() != FactState.PARTIAL) diagnostics.addAll(result.diagnostics());
        }
        List<ValueCandidate<FactValue>> candidates = new ArrayList<>();
        for (Map.Entry<FactValue, List<FactEvidence>> entry : grouped.entrySet()) {
            List<FactEvidence> evidence = List.copyOf(entry.getValue());
            candidates.add(
                    new ValueCandidate<>(
                            entry.getKey(),
                            ProviderFactReport.evidenceLevel(evidence),
                            ProviderFactReport.policySatisfied(query, evidence),
                            evidence));
        }
        FactState state = finalState(participating, candidates, recovered, diagnostics);
        List<SupportingFact<?>> supports = mergeSupports(supportingInputs);
        return new FactResult<>(
                state,
                complete
                        && state != FactState.INVALID
                        && state != FactState.FAILED
                        && state != FactState.PARTIAL,
                candidates,
                attempts,
                List.copyOf(diagnostics),
                supports,
                castRecovered(recovered));
    }

    /** Marks the intentionally unchecked generic conversion used after matching query kinds. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T extends FactValue> List<RecoveredCandidate<T>> castRecovered(
            List<RecoveredCandidate<?>> recovered) {
        return (List) List.copyOf(recovered);
    }

    /** Chooses the final state for merged candidates, recovery evidence, and diagnostics. */
    private static FactState finalState(
            List<FactResult<? extends FactValue>> results,
            List<ValueCandidate<FactValue>> candidates,
            List<RecoveredCandidate<?>> recovered,
            LinkedHashSet<StableCode> diagnostics) {
        if (hasInvalidDiagnostics(results)
                || results.stream().anyMatch(result -> result.state() == FactState.INVALID))
            return FactState.INVALID;
        if (results.stream().anyMatch(result -> result.state() == FactState.FAILED))
            return FactState.FAILED;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL)
                && results.stream()
                        .flatMap(result -> result.candidates().stream())
                        .flatMap(candidate -> candidate.evidence().stream())
                        .noneMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY))
            return FactState.PARTIAL;
        if (candidates.size() > 1
                || results.stream()
                        .anyMatch(
                                result ->
                                        result.state() == FactState.CONFLICT
                                                && result.candidates().isEmpty()))
            return FactState.CONFLICT;
        if (candidates.size() == 1) return FactState.VALUE;
        if (!recovered.isEmpty()) return FactState.PARTIAL;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL))
            return FactState.PARTIAL;
        if (!results.isEmpty()
                && results.stream().allMatch(result -> result.state() == FactState.UNSUPPORTED))
            return FactState.UNSUPPORTED;
        return FactState.NO_CANDIDATE;
    }

    /** Checks whether any contributing result carries diagnostics that invalidate its value. */
    private static boolean hasInvalidDiagnostics(List<FactResult<? extends FactValue>> results) {
        return results.stream()
                .anyMatch(
                        result ->
                                result.state() != FactState.PARTIAL
                                        && !result.diagnostics().isEmpty());
    }

    /** Determines whether a result contributes a usable candidate to the merge. */
    private static boolean applies(FactResult<?> result) {
        if (result.state() == FactState.UNSUPPORTED) return false;
        if (!result.candidates().isEmpty()) return true;
        if (result.state() != FactState.UNSUPPORTED && result.attempts().isEmpty()) return true;
        return result.attempts().stream()
                .anyMatch(
                        attempt ->
                                attempt.state() != FactAttempt.State.NO_INPUT
                                        && attempt.state() != FactAttempt.State.SKIPPED
                                        && (!(attempt instanceof FactAttempt.FromSource from)
                                                || from.source().state() != SourceState.BTF_ABSENT
                                                        && from.source().state()
                                                                != SourceState.SYMBOL_ABSENT));
    }

    /**
     * Merges supporting facts from all result inputs while preserving their dependency
     * relationships.
     */
    private static List<SupportingFact<?>> mergeSupports(
            List<FactResult<? extends FactValue>> results) {
        LinkedHashMap<FactQuery<?>, List<FactResult<? extends FactValue>>> roots =
                supportGroups(results);
        if (roots.isEmpty()) return List.of();
        java.util.HashMap<GroupKey, GroupNode> nodes = new java.util.HashMap<>();
        ArrayList<GroupNode> order = new ArrayList<>();
        ArrayDeque<GroupNode> pending = new ArrayDeque<>();
        for (Map.Entry<FactQuery<?>, List<FactResult<? extends FactValue>>> entry :
                roots.entrySet())
            pending.addLast(group(entry.getKey(), entry.getValue(), nodes, order));
        while (!pending.isEmpty()) {
            GroupNode node = pending.removeFirst();
            LinkedHashMap<FactQuery<?>, List<FactResult<? extends FactValue>>> children =
                    supportGroups(node.inputs);
            for (Map.Entry<FactQuery<?>, List<FactResult<? extends FactValue>>> entry :
                    children.entrySet())
                node.children.add(group(entry.getKey(), entry.getValue(), nodes, order));
            for (GroupNode child : node.children)
                if (!child.expanded) {
                    child.expanded = true;
                    pending.addLast(child);
                }
        }
        for (int index = order.size() - 1; index >= 0; index--) {
            GroupNode node = order.get(index);
            ArrayList<SupportingFact<?>> children = new ArrayList<>(node.children.size());
            for (GroupNode child : node.children) children.add(child.merged);
            node.merged = mergeSupportNode(node.query, node.inputs, children);
        }
        ArrayList<SupportingFact<?>> merged = new ArrayList<>(roots.size());
        for (FactQuery<?> query : roots.keySet())
            merged.add(nodes.get(new GroupKey(query, roots.get(query))).merged);
        return List.copyOf(merged);
    }

    /** Groups support results by query for recursive support merging. */
    private static LinkedHashMap<FactQuery<?>, List<FactResult<? extends FactValue>>> supportGroups(
            List<FactResult<? extends FactValue>> results) {
        LinkedHashMap<FactQuery<?>, List<FactResult<? extends FactValue>>> grouped =
                new LinkedHashMap<>();
        for (FactResult<? extends FactValue> result : results)
            for (SupportingFact<?> support : result.supportingFacts())
                grouped.computeIfAbsent(support.query(), ignored -> new ArrayList<>())
                        .add(support.result());
        return grouped;
    }

    /** Builds or reuses a group node for equivalent support inputs. */
    private static GroupNode group(
            FactQuery<?> query,
            List<FactResult<? extends FactValue>> inputs,
            Map<GroupKey, GroupNode> nodes,
            List<GroupNode> order) {
        GroupKey key = new GroupKey(query, inputs);
        GroupNode existing = nodes.get(key);
        if (existing != null) return existing;
        GroupNode created = new GroupNode(query, List.copyOf(inputs));
        nodes.put(key, created);
        order.add(created);
        return created;
    }

    /** Merges one support node and its candidate values into a supporting fact. */
    @SuppressWarnings("unchecked")
    private static SupportingFact<?> mergeSupportNode(
            FactQuery<?> query,
            List<FactResult<? extends FactValue>> results,
            List<SupportingFact<?>> supports) {
        FactQuery<FactValue> typedQuery = (FactQuery<FactValue>) query;
        LinkedHashMap<FactValue, List<FactEvidence>> grouped = new LinkedHashMap<>();
        List<FactAttempt> attempts = new ArrayList<>();
        LinkedHashSet<StableCode> diagnostics = new LinkedHashSet<>();
        boolean complete = true;
        ArrayList<RecoveredCandidate<?>> recovered = new ArrayList<>();
        for (FactResult<? extends FactValue> result : results) {
            complete &= result.complete();
            attempts.addAll(result.attempts());
            diagnostics.addAll(result.diagnostics());
            recovered.addAll(result.recoveredCandidates());
            for (ValueCandidate<?> candidate : result.candidates())
                grouped.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>())
                        .addAll(candidate.evidence());
        }
        List<ValueCandidate<FactValue>> candidates = new ArrayList<>();
        for (Map.Entry<FactValue, List<FactEvidence>> entry : grouped.entrySet()) {
            List<FactEvidence> evidence = List.copyOf(entry.getValue());
            candidates.add(
                    new ValueCandidate<>(
                            entry.getKey(),
                            ProviderFactReport.evidenceLevel(evidence),
                            ProviderFactReport.policySatisfied(typedQuery, evidence),
                            evidence));
        }
        FactState state = finalState(results, candidates, recovered, diagnostics);
        FactResult<FactValue> result =
                new FactResult<>(
                        state,
                        complete
                                && state != FactState.INVALID
                                && state != FactState.FAILED
                                && state != FactState.PARTIAL,
                        candidates,
                        attempts,
                        List.copyOf(diagnostics),
                        supports,
                        castRecovered(recovered));
        return new SupportingFact<>(typedQuery, result);
    }

    /** Checks attempt membership by object identity, preserving provenance identity. */
    private static boolean containsIdentity(
            List<ProviderAttempt> attempts, ProviderAttempt target) {
        for (ProviderAttempt attempt : attempts) if (attempt == target) return true;
        return false;
    }

    /** Casts a matched query to the value type needed to access its result. */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    /** Throws an invalid-combined-report exception naming the invalid field. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /**
     * Returns the request represented by this combined report.
     *
     * @return analysis request
     */
    @Override
    public AnalysisRequest request() {
        return request;
    }

    /**
     * Returns the producer build identity shared by the merged reports.
     *
     * @return producer build identity
     */
    @Override
    public ExtractorBuildIdentity producer() {
        return producer;
    }

    /**
     * Returns the ordered provider attempts represented by this report.
     *
     * @return provider attempts
     */
    @Override
    public List<ProviderAttempt> attempts() {
        return attempts;
    }

    /**
     * Returns the ordered source attempts represented by this report.
     *
     * @return source attempts
     */
    @Override
    public List<SourceAttempt> sources() {
        return sources;
    }

    /**
     * Returns the typed result for a query in this request.
     *
     * @param <T> fact value type
     * @param query fact query to evaluate
     * @return result for the query
     */
    @Override
    public <T extends FactValue> FactResult<T> result(FactQuery<T> query) {
        ModelSupport.require(query, "query");
        if (!request.queries().contains(query)) invalid("query");
        @SuppressWarnings("unchecked")
        FactResult<T> result = (FactResult<T>) facts.get(query);
        return result;
    }

    /** Accumulates equivalent support results before constructing their merged node. */
    private static final class GroupNode {
        final FactQuery<?> query;
        final List<FactResult<? extends FactValue>> inputs;
        final List<GroupNode> children = new ArrayList<>();
        SupportingFact<?> merged;
        boolean expanded;

        /** Initializes a support group with its query and contributing results. */
        GroupNode(FactQuery<?> query, List<FactResult<? extends FactValue>> inputs) {
            this.query = query;
            this.inputs = inputs;
        }
    }

    /** Keys support groups by query and the identities of their contributing results. */
    private static final class GroupKey {
        final FactQuery<?> query;
        final List<FactResult<? extends FactValue>> inputs;
        final int hash;

        /** Initializes a support-group key for one query and its result inputs. */
        GroupKey(FactQuery<?> query, List<FactResult<? extends FactValue>> inputs) {
            this.query = query;
            this.inputs = inputs;
            int value = query.hashCode();
            for (FactResult<?> input : inputs) value = 31 * value + System.identityHashCode(input);
            this.hash = value;
        }

        /** Computes a hash based on query and result identities. */
        @Override
        public int hashCode() {
            return hash;
        }

        /** Compares group keys using query equality and result identity. */
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof GroupKey that)
                    || !query.equals(that.query)
                    || inputs.size() != that.inputs.size()) return false;
            for (int index = 0; index < inputs.size(); index++)
                if (inputs.get(index) != that.inputs.get(index)) return false;
            return true;
        }
    }
}
