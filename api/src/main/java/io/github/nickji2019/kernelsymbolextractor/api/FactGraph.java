package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Identity-preserving closure of every object reference reachable from fact results. */
final class FactGraph {
    private FactGraph() {}

    static Ledger close(Iterable<? extends FactResult<?>> roots,
            Iterable<ProviderAttempt> initialAttempts, Iterable<SourceAttempt> initialSources) {
        ArrayList<ProviderAttempt> attempts = new ArrayList<>();
        ArrayList<SourceAttempt> sources = new ArrayList<>();
        Set<ProviderAttempt> knownAttempts = identitySet();
        Set<SourceAttempt> knownSources = identitySet();
        ArrayDeque<Object> work = new ArrayDeque<>();
        for (ProviderAttempt attempt : initialAttempts) {
            attempts.add(attempt);
            knownAttempts.add(attempt);
        }
        for (SourceAttempt source : initialSources) {
            sources.add(source);
            knownSources.add(source);
            add(source.providerAttempt(), attempts, knownAttempts);
        }
        for (FactResult<?> root : roots) work.push(root);
        Set<FactResult<?>> visitedResults = identitySet();
        Set<ValueCandidate<?>> visitedCandidates = identitySet();
        Set<SupportObservation> visitedObservations = identitySet();
        Set<ViewProvenance> visitedViews = identitySet();

        while (!work.isEmpty()) {
            Object item = work.pop();
            if (item instanceof FactResult<?> result) {
                if (!visitedResults.add(result)) continue;
                for (FactAttempt attempt : result.attempts()) {
                    if (attempt instanceof FactAttempt.FromProvider fromProvider)
                        add(fromProvider.provider(), attempts, knownAttempts);
                    else if (attempt instanceof FactAttempt.FromSource fromSource)
                        addSource(fromSource.source(), attempts, sources, knownAttempts, knownSources);
                }
                for (ValueCandidate<?> candidate : result.candidates()) work.push(candidate);
                for (SupportingFact<?> support : result.supportingFacts()) work.push(support.result());
            } else if (item instanceof ValueCandidate<?> candidate) {
                if (!visitedCandidates.add(candidate)) continue;
                for (CandidateEvidence evidence : candidate.evidence()) {
                    addSource(evidence.source(), attempts, sources, knownAttempts, knownSources);
                    work.push(evidence.location());
                    for (SupportObservation support : evidence.supports()) work.push(support);
                }
            } else if (item instanceof SupportObservation observation) {
                if (!visitedObservations.add(observation)) continue;
                observation.source().ifPresent(source -> addSource(source, attempts, sources,
                        knownAttempts, knownSources));
                work.push(observation.location());
                for (SupportObservation support : observation.supports()) work.push(support);
                observation.dependencyLink().ifPresent(link -> work.push(link.candidate()));
            } else if (item instanceof EvidenceLocation.ViewAndLeaf viewAndLeaf) {
                addView(viewAndLeaf.provenance(), attempts, sources, knownAttempts, knownSources,
                        visitedViews);
                addSource(viewAndLeaf.source(), attempts, sources, knownAttempts, knownSources);
                work.push(viewAndLeaf.viewLocation());
                work.push(viewAndLeaf.leafLocation());
            }
        }
        return new Ledger(List.copyOf(attempts), List.copyOf(sources));
    }

    static void validateProviderGraph(java.util.Map<FactQuery<?>,
            FactResult<? extends FactValue>> facts, ProviderKind owner, ProviderAttempt ownerAttempt) {
        ArrayDeque<Node> pending = new ArrayDeque<>();
        for (java.util.Map.Entry<FactQuery<?>, FactResult<? extends FactValue>> entry : facts.entrySet())
            pending.push(new Node(entry.getKey(), entry.getValue(), true));
        java.util.HashSet<ValidationKey> visited = new java.util.HashSet<>();
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (!visited.add(new ValidationKey(node.query, node.result, node.top))) continue;
            for (FactAttempt attempt : node.result.attempts()) {
                if (!attempt.query().equals(node.query)
                        || node.top && (attempt instanceof FactAttempt.FromProvider fromProvider
                                && fromProvider.provider() != ownerAttempt
                                || attempt instanceof FactAttempt.FromSource fromSource
                                        && fromSource.source().providerAttempt() != ownerAttempt))
                    invalid("attempts");
            }
            for (ValueCandidate<?> candidate : node.result.candidates())
                for (CandidateEvidence evidence : candidate.evidence()) {
                    SourceAttempt source = evidence.source();
                    if (source.state() != SourceState.READY || !source.scope().equals(node.query.scope())
                            || evidence.factKind() != node.query.factKind()
                            || !evidence.method().supports(node.query())
                            || evidence.providerKind() != source.providerAttempt().kind()
                            || node.top && (evidence.providerKind() != owner
                                    || source.providerAttempt() != ownerAttempt)
                            || !ProviderFactReport.supportsMatch(node.query(), evidence.supports(), source,
                                    node.result.supportingFacts())) invalid("evidence");
                }
            for (SupportingFact<?> support : node.result.supportingFacts())
                pending.push(new Node(support.query(), support.result(), false));
        }
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    private record Node(FactQuery<?> query, FactResult<?> result, boolean top) {}

    private static final class ValidationKey {
        final FactQuery<?> query;
        final FactResult<?> result;
        final boolean top;
        ValidationKey(FactQuery<?> query, FactResult<?> result, boolean top) {
            this.query = query;
            this.result = result;
            this.top = top;
        }
        @Override public int hashCode() {
            return 31 * (31 * query.hashCode() + System.identityHashCode(result)) + Boolean.hashCode(top);
        }
        @Override public boolean equals(Object other) {
            return other instanceof ValidationKey that && query.equals(that.query)
                    && result == that.result && top == that.top;
        }
    }

    private static void addView(ViewProvenance root, List<ProviderAttempt> attempts,
            List<SourceAttempt> sources, Set<ProviderAttempt> knownAttempts,
            Set<SourceAttempt> knownSources, Set<ViewProvenance> visited) {
        ArrayDeque<ViewProvenance> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            ViewProvenance view = pending.pop();
            if (!visited.add(view)) continue;
            if (view instanceof ViewProvenance.SingleSourcePath path) {
                addSource(path.root(), attempts, sources, knownAttempts, knownSources);
                addSource(path.source(), attempts, sources, knownAttempts, knownSources);
            } else {
                for (ViewProvenance.Contribution contribution :
                        ((ViewProvenance.CompositeView) view).contributions()) {
                    contribution.source().ifPresent(source -> addSource(source, attempts, sources,
                            knownAttempts, knownSources));
                    pending.push(contribution.inputProvenance());
                }
            }
        }
    }

    private static void addSource(SourceAttempt source, List<ProviderAttempt> attempts,
            List<SourceAttempt> sources, Set<ProviderAttempt> knownAttempts,
            Set<SourceAttempt> knownSources) {
        if (knownSources.add(source)) sources.add(source);
        add(source.providerAttempt(), attempts, knownAttempts);
    }

    private static void add(ProviderAttempt attempt, List<ProviderAttempt> attempts,
            Set<ProviderAttempt> knownAttempts) {
        if (knownAttempts.add(attempt)) attempts.add(attempt);
    }

    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    record Ledger(List<ProviderAttempt> attempts, List<SourceAttempt> sources) {}
}
