/*
 * Validates fact dependencies and closes the set of reachable provider and source attempts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.*;
import java.util.stream.Collectors;

/** Identity-preserving closure of every object reference reachable from fact results. */
final class FactGraph {
    /** Prevents construction of this static graph-validation utility. */
    private FactGraph() {}

    /**
     * Checks that a result and its candidate evidence satisfy the query's type and provenance
     * constraints.
     */
    static void validateQueryResult(FactQuery<?> query, FactResult<?> result) {
        for (FactAttempt attempt : result.attempts()) {
            Optional<CodeRuleObservation> code =
                    attempt instanceof FactAttempt.FromSource from
                            ? from.codeRule()
                            : attempt instanceof FactAttempt.FromProvider from
                                    ? from.codeRule()
                                    : Optional.empty();
            if (code.isPresent()
                    && (!code.get().rule().target().matches(query)
                            || !codeDependenciesPresent(code.get(), result)))
                invalid("codeAttempt");
        }
        for (RecoveredCandidate<?> recovered : result.recoveredCandidates()) {
            if (!recovered.query().equals(query)
                    || !query.valueClass().isInstance(recovered.value())
                    || recovered.evidence().source().providerAttempt().kind() != ProviderKind.BTF
                    || recovered.evidence().source().state() != SourceState.PARTIAL
                    || !recovered.evidence().method().supports(query)
                    || !recovered.evidence().source().scope().equals(query.scope())
                    || !validDamage(recovered.damage(), recovered.evidence().source()))
                invalid("recoveredCandidates");
        }
        if (result.state() == FactState.PARTIAL
                && (result.complete() || !result.candidates().isEmpty())) invalid("partial");
        for (ValueCandidate<?> candidate : result.candidates()) {
            if (!query.valueClass().isInstance(candidate.value())) invalid("result");
            for (FactEvidence evidence : candidate.evidence())
                if (evidence instanceof CandidateEvidence ordinary
                        && ordinary.codeRule().isPresent()) {
                    var observation = ordinary.codeRule().get();
                    if (!observation.rule().target().matches(query)) invalid("codeTarget");
                    var witnesses = observation.semanticProof().orElseThrow().witnesses();
                    List<Integer> selected = new ArrayList<>();
                    if (observation.rule() instanceof MemberOffsetRule member) {
                        if (!(candidate.value() instanceof FactValue.OffsetValue))
                            invalid("codeTarget");
                        var value = (FactValue.OffsetValue) candidate.value();
                        if (value.offsetBase() != OffsetBase.STRUCT_MEMBER)
                            invalid("codeOffsetBase");
                        for (int i = 0; i < witnesses.size(); i++)
                            if (value.value()
                                    .equals(witnesses.get(i).offsetBindings().get(member.output())))
                                selected.add(i);
                    } else {
                        if (!(candidate.value() instanceof FactValue.FlagValue))
                            invalid("codeTarget");
                        var value = (FactValue.FlagValue) candidate.value();
                        for (int i = 0; i < witnesses.size(); i++)
                            if (witnesses
                                    .get(i)
                                    .predicateValue()
                                    .equals(Optional.of(value.value()))) selected.add(i);
                    }
                    if (!ordinary.codeSelection().orElseThrow().witnessIndexes().equals(selected)
                            || !codeDependenciesPresent(observation, result)
                            || result.attempts().stream()
                                    .noneMatch(
                                            a ->
                                                    a instanceof FactAttempt.FromSource from
                                                            && from.source() == ordinary.source()
                                                            && from.codeRule().orElse(null)
                                                                    == observation))
                        invalid("codeSelection");
                }
            if (query instanceof FactQuery.PhysicalRegion region) {
                if (!(candidate.value() instanceof FactValue.PhysicalRegionValue value)
                        || !value.label().equals(region.label())) invalid("result");
                for (FactEvidence evidence : candidate.evidence())
                    if (evidence.providerKind() == ProviderKind.PHYSICAL_LAYOUT
                            && (!(evidence instanceof CandidateEvidence ordinary)
                                    || !ordinary.method()
                                            .equals(
                                                    EvidenceMethod.forQuery(
                                                            ProviderKind.PHYSICAL_LAYOUT, query))))
                        invalid("evidence");
            } else if (query instanceof FactQuery.KernelPhysicalLoad
                    || query instanceof FactQuery.KernelPhysicalOffset) {
                for (FactEvidence evidence : candidate.evidence())
                    if (evidence.providerKind() == ProviderKind.PHYSICAL_LAYOUT) invalid("result");
            }
        }
    }

    /** Validates every query-result pair in a report map. */
    static void validateQueryResults(
            java.util.Map<FactQuery<?>, FactResult<? extends FactValue>> facts) {
        ArrayDeque<Node> pending = new ArrayDeque<>();
        for (java.util.Map.Entry<FactQuery<?>, FactResult<? extends FactValue>> entry :
                facts.entrySet()) pending.push(new Node(entry.getKey(), entry.getValue(), true));
        java.util.HashSet<ValidationKey> visited = new java.util.HashSet<>();
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (!visited.add(new ValidationKey(node.query, node.result, node.top))) continue;
            validateQueryResult(node.query, node.result);
            for (SupportingFact<?> support : node.result.supportingFacts())
                pending.push(new Node(support.query(), support.result(), false));
        }
    }

    /**
     * Checks whether the required supporting dependencies for code evidence are present in a
     * result.
     */
    private static boolean codeDependenciesPresent(
            CodeRuleObservation observation, FactResult<?> result) {
        if (!observation.complete() && result.complete()) return false;
        for (var dependency : observation.dependencies()) {
            boolean included =
                    result.supportingFacts().stream()
                            .anyMatch(
                                    merged ->
                                            merged.query().equals(dependency.query())
                                                    && merged.result()
                                                            .attempts()
                                                            .containsAll(
                                                                    dependency.result().attempts())
                                                    && merged.result()
                                                            .diagnostics()
                                                            .containsAll(
                                                                    dependency
                                                                            .result()
                                                                            .diagnostics())
                                                    && (dependency.result().complete()
                                                            || !merged.result().complete())
                                                    && dependency.result().candidates().stream()
                                                            .allMatch(
                                                                    candidate ->
                                                                            merged
                                                                                    .result()
                                                                                    .candidates()
                                                                                    .stream()
                                                                                    .anyMatch(
                                                                                            value ->
                                                                                                    value.value()
                                                                                                                    .equals(
                                                                                                                            candidate
                                                                                                                                    .value())
                                                                                                            && value.evidence()
                                                                                                                    .containsAll(
                                                                                                                            candidate
                                                                                                                                    .evidence()))));
            if (!included) return false;
        }
        return true;
    }

    /**
     * Collects the provider attempts and source attempts reachable from root results and initial
     * provenance.
     */
    static Ledger close(
            Iterable<? extends FactResult<?>> roots,
            Iterable<ProviderAttempt> initialAttempts,
            Iterable<SourceAttempt> initialSources) {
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
                    if (attempt instanceof FactAttempt.FromProvider fromProvider) {
                        add(fromProvider.provider(), attempts, knownAttempts);
                        fromProvider
                                .codeRule()
                                .ifPresent(
                                        code ->
                                                code.dependencies()
                                                        .forEach(dep -> work.push(dep.result())));
                    } else if (attempt instanceof FactAttempt.FromSource fromSource) {
                        addSource(
                                fromSource.source(),
                                attempts,
                                sources,
                                knownAttempts,
                                knownSources);
                        fromSource
                                .codeRule()
                                .ifPresent(
                                        code ->
                                                code.dependencies()
                                                        .forEach(dep -> work.push(dep.result())));
                        fromSource
                                .viewProvenance()
                                .ifPresent(
                                        path ->
                                                addView(
                                                        path,
                                                        attempts,
                                                        sources,
                                                        knownAttempts,
                                                        knownSources,
                                                        visitedViews));
                    }
                }
                for (ValueCandidate<?> candidate : result.candidates()) work.push(candidate);
                for (RecoveredCandidate<?> recovered : result.recoveredCandidates())
                    work.push(recovered);
                for (SupportingFact<?> support : result.supportingFacts())
                    work.push(support.result());
            } else if (item instanceof RecoveredCandidate<?> recovered) {
                addSource(
                        recovered.evidence().source(),
                        attempts,
                        sources,
                        knownAttempts,
                        knownSources);
                work.push(recovered.evidence().location());
                for (DamageRange range : recovered.damage().checkedRanges())
                    work.push(range.sourceLocation());
                for (DamageRange range : recovered.damage().unknownRanges())
                    work.push(range.sourceLocation());
            } else if (item instanceof ValueCandidate<?> candidate) {
                if (!visitedCandidates.add(candidate)) continue;
                for (FactEvidence evidence : candidate.evidence()) {
                    addSource(evidence.source(), attempts, sources, knownAttempts, knownSources);
                    work.push(evidence.location());
                    for (SupportObservation support : evidence.supports()) work.push(support);
                }
            } else if (item instanceof SupportObservation observation) {
                if (!visitedObservations.add(observation)) continue;
                observation
                        .source()
                        .ifPresent(
                                source ->
                                        addSource(
                                                source,
                                                attempts,
                                                sources,
                                                knownAttempts,
                                                knownSources));
                work.push(observation.location());
                for (SupportObservation support : observation.supports()) work.push(support);
                observation.dependencyLink().ifPresent(link -> work.push(link.candidate()));
            } else if (item instanceof EvidenceLocation.ViewAndLeaf viewAndLeaf) {
                addView(
                        viewAndLeaf.provenance(),
                        attempts,
                        sources,
                        knownAttempts,
                        knownSources,
                        visitedViews);
                addSource(viewAndLeaf.source(), attempts, sources, knownAttempts, knownSources);
                work.push(viewAndLeaf.viewLocation());
                work.push(viewAndLeaf.leafLocation());
            }
        }
        return new Ledger(List.copyOf(attempts), List.copyOf(sources));
    }

    /**
     * Checks that a provider report's dependency graph is consistent with its owner and primary
     * sources.
     */
    static void validateProviderGraph(
            java.util.Map<FactQuery<?>, FactResult<? extends FactValue>> facts,
            ProviderKind owner,
            ProviderAttempt ownerAttempt,
            List<SourceAttempt> primarySources) {
        ArrayDeque<Node> pending = new ArrayDeque<>();
        for (java.util.Map.Entry<FactQuery<?>, FactResult<? extends FactValue>> entry :
                facts.entrySet()) pending.push(new Node(entry.getKey(), entry.getValue(), true));
        validateQueryResults(facts);
        java.util.HashSet<ValidationKey> visited = new java.util.HashSet<>();
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (!visited.add(new ValidationKey(node.query, node.result, node.top))) continue;
            validateQueryResult(node.query, node.result);
            for (RecoveredCandidate<?> recovered : node.result.recoveredCandidates()) {
                SourceAttempt source = recovered.evidence().source();
                boolean sourceOwned =
                        node.top
                                ? owner == ProviderKind.BTF
                                        && source.providerAttempt() == ownerAttempt
                                        && containsIdentity(primarySources, source)
                                : source.providerAttempt().kind() == ProviderKind.BTF
                                        && hasNodeProviderAttempt(
                                                node.result, source.providerAttempt());
                if (!sourceOwned) invalid("recoveredCandidates");
            }
            for (FactAttempt attempt : node.result.attempts()) {
                if (!attempt.query().equals(node.query)
                        || node.top
                                && (attempt instanceof FactAttempt.FromProvider fromProvider
                                                && fromProvider.provider() != ownerAttempt
                                        || attempt instanceof FactAttempt.FromSource fromSource
                                                && (fromSource.source().providerAttempt()
                                                                != ownerAttempt
                                                        || fromSource.viewProvenance().stream()
                                                                .anyMatch(
                                                                        path ->
                                                                                !allSourcesOwnedBy(
                                                                                        path,
                                                                                        ownerAttempt)))))
                    invalid("attempts");
            }
            for (ValueCandidate<?> candidate : node.result.candidates())
                for (FactEvidence evidence : candidate.evidence()) {
                    SourceAttempt source = evidence.source();
                    boolean recoveredSource =
                            evidence instanceof RecoveryEvidence recovery
                                    && recovery.source().state() == SourceState.PARTIAL
                                    && recovery.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                                    && source.providerAttempt().kind() == ProviderKind.BTF
                                    && hasRecoveryMatch(
                                            node.result, node.query, candidate, recovery)
                                    && (!node.top
                                            || owner == ProviderKind.BTF
                                                    && source.providerAttempt() == ownerAttempt
                                                    && containsIdentity(primarySources, source));
                    if ((!recoveredSource && source.state() != SourceState.READY)
                            || !source.scope().equals(node.query.scope())
                            || evidence instanceof CandidateEvidence ordinary
                                    && ordinary.factKind() != node.query.factKind()
                            || evidence instanceof RecoveryEvidence recovered
                                    && (!recovered.source().scope().equals(node.query.scope())
                                            || recovered.source().state() != SourceState.PARTIAL
                                            || recovered.status()
                                                    != RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                                            || !hasRecoveryMatch(
                                                    node.result, node.query, candidate, recovered)
                                            || node.top
                                                    && (owner != ProviderKind.BTF
                                                            || recovered.source().providerAttempt()
                                                                    != ownerAttempt
                                                            || !containsIdentity(
                                                                    primarySources, source)))
                            || !(evidence instanceof CandidateEvidence)
                                    && !(evidence instanceof RecoveryEvidence)
                            || !evidence.method().supports(node.query())
                            || evidence.providerKind() != source.providerAttempt().kind()
                            || node.top
                                    && (evidence.providerKind() != owner
                                            || source.providerAttempt() != ownerAttempt)
                            || !ProviderFactReport.supportsMatch(
                                    node.query(),
                                    evidence.supports(),
                                    source,
                                    node.result.supportingFacts())) invalid("evidence");
                }
            for (SupportingFact<?> support : node.result.supportingFacts())
                pending.push(new Node(support.query(), support.result(), false));
        }
    }

    /** Checks whether recovery evidence matches a candidate and its query. */
    private static boolean hasRecoveryMatch(
            FactResult<?> result,
            FactQuery<?> query,
            ValueCandidate<?> candidate,
            RecoveryEvidence evidence) {
        int recoveryCount = 0;
        for (RecoveredCandidate<?> recovered : result.recoveredCandidates())
            if (recovered.query().equals(query)
                    && recovered.value().equals(candidate.value())
                    && recovered.evidence() == evidence) recoveryCount++;
        int promotedCount = 0;
        for (ValueCandidate<?> resultCandidate : result.candidates())
            for (FactEvidence candidateEvidence : resultCandidate.evidence())
                if (candidateEvidence == evidence) promotedCount++;
        return recoveryCount == 1 && promotedCount == 1;
    }

    /** Checks whether a result contains the specified provider attempt in its graph. */
    private static boolean hasNodeProviderAttempt(FactResult<?> result, ProviderAttempt provider) {
        for (FactAttempt attempt : result.attempts())
            if (attempt instanceof FactAttempt.FromProvider fromProvider
                    && fromProvider.provider() == provider) return true;
        return false;
    }

    /** Checks list membership by object identity. */
    private static boolean containsIdentity(List<?> values, Object expected) {
        for (Object value : values) if (value == expected) return true;
        return false;
    }

    /** Validates damage evidence against the source it describes. */
    private static boolean validDamage(DamageObservation damage, SourceAttempt source) {
        if (source.sourceByteCount() == null) return false;
        UInt64 rootSize = source.sourceByteCount();
        for (DamageRange range :
                java.util.stream.Stream.concat(
                                damage.checkedRanges().stream(), damage.unknownRanges().stream())
                        .collect(Collectors.toList())) {
            if (range.sourceLocation() instanceof EvidenceLocation.ArtifactByteRange location) {
                if (!sameRange(range.logicalRange(), location) || !rangeWithin(location, rootSize))
                    return false;
                continue;
            }
            if (!(range.sourceLocation() instanceof EvidenceLocation.ViewAndLeaf mapped)
                    || mapped.source() != source
                    || !(mapped.provenance() instanceof ViewProvenance.SingleSourcePath path)
                    || path.source() != source
                    || path.root() != source
                    || !(mapped.viewLocation() instanceof EvidenceLocation.ArtifactByteRange view)
                    || !(mapped.leafLocation() instanceof EvidenceLocation.ArtifactByteRange leaf)
                    || !sameRange(range.logicalRange(), view)
                    || !rangeWithin(leaf, rootSize)) return false;
            UInt64 viewSize =
                    path.steps().isEmpty()
                            ? rootSize
                            : path.steps().get(path.steps().size() - 1).outputByteCount();
            if (!rangeWithin(view, viewSize)) return false;
        }
        return true;
    }

    /** Checks whether an artifact interval equals a recorded byte range. */
    private static boolean sameRange(
            CheckedInterval interval, EvidenceLocation.ArtifactByteRange range) {
        return interval.start().equals(range.offset())
                && interval.endExclusive().equals(addExact(range.offset(), range.length()));
    }

    /** Checks whether a byte range lies within an unsigned bound. */
    private static boolean rangeWithin(EvidenceLocation.ArtifactByteRange range, UInt64 bound) {
        java.math.BigInteger offset = new java.math.BigInteger(range.offset().toUnsignedString());
        java.math.BigInteger length = new java.math.BigInteger(range.length().toUnsignedString());
        java.math.BigInteger limit = new java.math.BigInteger(bound.toUnsignedString());
        return length.signum() > 0
                && offset.compareTo(limit) <= 0
                && offset.add(length).compareTo(limit) <= 0;
    }

    /** Adds unsigned offset and length while rejecting overflow. */
    private static UInt64 addExact(UInt64 offset, UInt64 length) {
        java.math.BigInteger end =
                new java.math.BigInteger(offset.toUnsignedString())
                        .add(new java.math.BigInteger(length.toUnsignedString()));
        return end.bitLength() > 64 ? null : UInt64.fromBits(end.longValue());
    }

    /** Throws an invalid-graph exception naming the offending field. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /** Checks that all leaf sources in a view provenance belong to the expected provider. */
    private static boolean allSourcesOwnedBy(ViewProvenance root, ProviderAttempt owner) {
        Set<ViewProvenance> visited = identitySet();
        ArrayDeque<ViewProvenance> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            ViewProvenance view = pending.pop();
            if (!visited.add(view)) continue;
            if (view instanceof ViewProvenance.SingleSourcePath path) {
                if (path.root().providerAttempt() != owner
                        || path.source().providerAttempt() != owner) return false;
            } else
                for (ViewProvenance.Contribution item :
                        ((ViewProvenance.CompositeView) view).contributions())
                    pending.push(item.inputProvenance());
        }
        return true;
    }

    /** Adds view provenance and all of its referenced attempts and sources to the closed ledger. */
    private static void addView(
            ViewProvenance root,
            List<ProviderAttempt> attempts,
            List<SourceAttempt> sources,
            Set<ProviderAttempt> knownAttempts,
            Set<SourceAttempt> knownSources,
            Set<ViewProvenance> visited) {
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
                    contribution
                            .source()
                            .ifPresent(
                                    source ->
                                            addSource(
                                                    source,
                                                    attempts,
                                                    sources,
                                                    knownAttempts,
                                                    knownSources));
                    pending.push(contribution.inputProvenance());
                }
            }
        }
    }

    /** Adds a source and its owning attempt to the ledger if not already present. */
    private static void addSource(
            SourceAttempt source,
            List<ProviderAttempt> attempts,
            List<SourceAttempt> sources,
            Set<ProviderAttempt> knownAttempts,
            Set<SourceAttempt> knownSources) {
        if (knownSources.add(source)) sources.add(source);
        add(source.providerAttempt(), attempts, knownAttempts);
    }

    /** Adds a provider attempt once, preserving first-seen order. */
    private static void add(
            ProviderAttempt attempt,
            List<ProviderAttempt> attempts,
            Set<ProviderAttempt> knownAttempts) {
        if (knownAttempts.add(attempt)) attempts.add(attempt);
    }

    /** Creates a set that compares elements by object identity. */
    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /** Represents one query result node and whether it is a root of the traversal. */
    private record Node(FactQuery<?> query, FactResult<?> result, boolean top) {}

    /** Keys traversal validation by query, result identity, and root status. */
    private record ValidationKey(FactQuery<?> query, FactResult<?> result, boolean top) {
        /** Computes a hash using query equality and result identity. */
        @Override
        public int hashCode() {
            return 31 * (31 * query.hashCode() + System.identityHashCode(result))
                    + Boolean.hashCode(top);
        }

        /** Compares validation keys by query value and result identity. */
        @Override
        public boolean equals(Object other) {
            return other instanceof ValidationKey that
                    && query.equals(that.query)
                    && result == that.result
                    && top == that.top;
        }
    }

    /** Returns the closed provider and source attempt lists reachable from report roots. */
    record Ledger(List<ProviderAttempt> attempts, List<SourceAttempt> sources) {}
}
