/*
 * Coordinates declared code rules with matching requests, prepared ARM64 images, symbol
 * dependencies, and semantic observations.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.*;
import java.util.*;
import java.util.function.Consumer;

/** Schedules declared relations against prepared input and returns ordinary ledger observations. */
public final class CodeRuleCoordinator {
    /** Prevents construction of this static coordinator. */
    private CodeRuleCoordinator() {}

    /** Returns whether the request includes code-only or code-rule-supported work. */
    public static boolean requested(AnalysisRequest request, CodeRuleSet rules) {
        return request.queries().stream()
                .anyMatch(
                        query ->
                                onlyCode(query)
                                        || query instanceof FactQuery.CodePredicate
                                        || rules.rules().stream()
                                                .anyMatch(rule -> applies(query, rule)));
    }

    /** Returns whether the query permits only the ARM64 disassembly provider. */
    private static boolean onlyCode(FactQuery<?> query) {
        return query.providers().kinds().equals(Set.of(ProviderKind.ARM64_DISASSEMBLY));
    }

    /** Checks whether a query permits ARM64 disassembly and matches the rule's code target. */
    private static boolean applies(FactQuery<?> query, CodeRule rule) {
        return query.providers().allows(ProviderKind.ARM64_DISASSEMBLY)
                && query.matchesCodeTarget(rule.target());
    }

    /**
     * Adds any symbol lookups required by applicable rules to the planned dependency graph as
     * hidden queries.
     */
    public static FactDependencyGraph plan(FactDependencyGraph graph, CodeRuleSet rules) {
        if (rules.rules().isEmpty()) return graph;
        List<FactQuery<?>> queries = new ArrayList<>(graph.getPlannedRequest().queries());
        List<FactQuery<?>> hidden = new ArrayList<>(graph.getHiddenQueries());
        for (var query : graph.getCallerQueries())
            for (var rule : rules.rules())
                if (applies(query, rule))
                    for (var required : required(rule))
                        if (!queries.contains(required)) {
                            queries.add(required);
                            hidden.add(required);
                        }
        return new FactDependencyGraph(
                graph.getCallerRequest(),
                new AnalysisRequest(queries),
                graph.getCallerQueries(),
                hidden,
                graph.getEdges());
    }

    /** Creates a symbol lookup in text-relative address space using the symbol provider. */
    private static FactQuery.SymbolLookup symbol(String name) {
        return FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL);
    }

    /** Creates a static-virtual lookup for the kernel text base symbol. */
    private static FactQuery.SymbolLookup staticText() {
        return FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL);
    }

    /**
     * Visits each pattern leaf that contributes dependencies, skipping offset-difference
     * constraints.
     */
    private static void leaves(RulePattern pattern, Consumer<RulePattern> visit) {
        if (pattern instanceof RulePattern.WithAccessSeparation separation) {
            visit.accept(separation);
            leaves(separation.child(), visit);
        } else if (pattern instanceof RulePattern.WithMemorySeparation separation) {
            visit.accept(separation);
            leaves(separation.child(), visit);
        } else if (pattern instanceof RulePattern.WithPrivateMemory memory) {
            leaves(memory.child(), visit);
        } else if (pattern instanceof RulePattern.OnFirstAtomic select) {
            leaves(select.child(), visit);
        } else if (pattern instanceof RulePattern.CaptureAtomicResult capture) {
            visit.accept(capture);
            leaves(capture.child(), visit);
        } else if (pattern instanceof RulePattern.CaptureValue capture) {
            visit.accept(capture);
            leaves(capture.child(), visit);
        } else if (pattern instanceof RulePattern.Guarded guarded)
            leaves(guarded.child(), visit);
        else if (pattern instanceof RulePattern.All all)
            all.children().forEach(p -> leaves(p, visit));
        else if (pattern instanceof RulePattern.Any any)
            any.children().forEach(p -> leaves(p, visit));
        else if (!(pattern instanceof RulePattern.DifferentOffsets)) visit.accept(pattern);
    }

    /**
     * Collects the symbol queries needed to evaluate a rule's scopes, callees, and global-address
     * roots.
     */
    private static List<FactQuery<?>> required(CodeRule rule) {
        Set<FactQuery<?>> result = new LinkedHashSet<>();
        leaves(
                rule.pattern(),
                leaf -> {
                    if (leaf instanceof RulePattern.WithAccessSeparation separation) {
                        for (var access : separation.accesses())
                            for (CodeRoot declared : CodeExpression.roots(access.address())) {
                                while (declared instanceof CodeRoot.PointerLoad pointer) declared = pointer.parent();
                                if (declared instanceof CodeRoot.GlobalAddress global) {
                                    result.add(symbol(global.symbol())); result.add(staticText());
                                }
                            }
                        return;
                    }
                    if (leaf instanceof RulePattern.WithMemorySeparation separation) {
                        for (var span : separation.spans()) if (span.root() instanceof CodeRoot.GlobalAddress global) {
                            result.add(symbol(global.symbol()));
                            result.add(staticText());
                        }
                        return;
                    }
                    CodeScope scope;
                    CodeRoot root;
                    List<CodeExpression> expressions = new ArrayList<>();
                    if (leaf instanceof RulePattern.Returns r) {
                        scope = r.scope();
                        root = r.root();
                        r.cases().forEach(c -> expressions.add(c.expression()));
                    } else if (leaf instanceof RulePattern.CallArgument c) {
                        scope = c.scope();
                        root = c.root();
                        expressions.add(c.expression());
                        result.add(symbol(c.callee()));
                    } else if (leaf instanceof RulePattern.CallArguments c) {
                        scope = c.scope();
                        root = null;
                        result.add(symbol(c.callee()));
                        c.inputs().forEach(input -> expressions.add(input.expression()));
                    } else if (leaf instanceof RulePattern.Exists e) {
                        scope = e.scope();
                        root = null;
                    } else if (leaf instanceof RulePattern.AtomicAccess atomic) {
                        scope = atomic.scope();
                        root = null;
                        expressions.add(atomic.address());
                        expressions.addAll(atomic.operands());
                    } else if (leaf instanceof RulePattern.Store store) {
                        scope = store.scope();
                        root = null;
                        expressions.add(store.address());
                        expressions.add(store.value());
                    } else if (leaf instanceof RulePattern.CompareAt compare) {
                        scope = compare.scope();
                        root = null;
                        expressions.add(compare.condition().left());
                        expressions.add(compare.condition().right());
                    } else if (leaf instanceof RulePattern.CaptureAtomicResult capture) {
                        scope = capture.access().scope(); root = null;
                        expressions.add(capture.access().address());
                        expressions.addAll(capture.access().operands());
                        expressions.add(capture.condition().left()); expressions.add(capture.condition().right());
                    } else if (leaf instanceof RulePattern.CaptureValue capture) {
                        scope = capture.scope(); root = null;
                        expressions.add(capture.expected());
                        expressions.add(capture.condition().left()); expressions.add(capture.condition().right());
                    } else {
                        var at = (RulePattern.ValueAt) leaf;
                        scope = at.scope();
                        root = at.root();
                        expressions.add(at.expression());
                    }
                    result.add(symbol(scope.function()));
                    scope.callees().forEach(name -> result.add(symbol(name)));
                    Set<CodeRoot> roots = new LinkedHashSet<>();
                    if (root != null)
                        roots.add(root);
                    expressions.forEach(e -> roots.addAll(CodeExpression.roots(e)));
                    for (CodeRoot declared : roots) {
                        root = declared;
                        while (root instanceof CodeRoot.PointerLoad pointer)
                            root = pointer.parent();
                        if (root instanceof CodeRoot.GlobalAddress global) {
                            result.add(symbol(global.symbol()));
                            result.add(staticText());
                        }
                    }
                });
        return List.copyOf(result);
    }

    /**
     * Evaluates applicable rules against prepared ARM64 images and returns their observation
     * batches, closing the shared semantic session before returning.
     */
    public static List<ObservationBatch> collect(
            AnalysisRequest request,
            CodeRuleSet rules,
            List<KernelResource> resources,
            FactReport dependencies,
            PreparedResourcesAccess.CallBorrow borrow) {
        List<ObservationBatch> batches = new ArrayList<>();
        ArrayDeque<Scheduled> pending = new ArrayDeque<>();
        SemanticCodeSession session = new SemanticCodeSession(borrow);
        Throwable primary = null;
        Aarch64Decoder.Factory factory = null;
        try {
            for (var query : request.queries()) {
                if (!query.providers().allows(ProviderKind.ARM64_DISASSEMBLY)) continue;
                List<CodeRule> applicable =
                        rules.rules().stream()
                                .filter(rule -> applies(query, rule))
                                .collect(java.util.stream.Collectors.toList());
                if (applicable.isEmpty()) {
                    if (onlyCode(query) || query instanceof FactQuery.CodePredicate)
                        batches.add(unsupported(query, dependencies.producer()));
                    continue;
                }
                for (var rule : applicable) {
                    List<Arm64Image> images =
                            resources.stream()
                                    .filter(r -> r instanceof Arm64Image)
                                    .map(r -> (Arm64Image) r)
                                    .collect(java.util.stream.Collectors.toList());
                    if (images.isEmpty()) {
                        batches.add(noInput(query, rule, dependencies.producer()));
                        continue;
                    }
                    if (factory == null) factory = Aarch64DecoderDiscovery.discover();
                    for (var image : images) {
                        pending.add(new Scheduled(batches.size(),
                                prepare(query, rule, image, dependencies, factory, session)));
                        batches.add(null);
                    }
                }
            }
            while (!pending.isEmpty()) {
                session.checkpoint();
                Scheduled next = pending.removeFirst();
                ObservationBatch completed = next.work.advance();
                if (completed == null) pending.addLast(next);
                else batches.set(next.index, completed);
            }
            return batches;
        } catch (RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            session.close(primary);
        }
    }

    /** Builds an unsupported observation for a code query with no applicable rule. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch unsupported(FactQuery query, ExtractorBuildIdentity producer) {
        StableCode reason = new StableCode("code.rule_unsupported");
        var provider =
                new ProviderAttempt(
                        ProviderKind.ARM64_DISASSEMBLY,
                        ProviderTerminalState.NOT_APPLICABLE,
                        reason,
                        producer,
                        List.of());
        var result =
                new FactResult(
                        FactState.UNSUPPORTED,
                        false,
                        List.of(),
                        List.of(
                                new FactAttempt.FromProvider(
                                        query, provider, FactAttempt.State.UNAVAILABLE, reason)),
                        List.of());
        return new ObservationBatch(
                AnalysisRequest.of(query),
                producer,
                provider.kind(),
                List.of(new FactEntry(query, result)),
                List.of(provider),
                List.of());
    }

    /** Builds a no-input observation for an applicable rule when no ARM64 image is available. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch noInput(
            FactQuery query, CodeRule rule, ExtractorBuildIdentity producer) {
        StableCode reason = new StableCode("code.no_input");
        var provider =
                new ProviderAttempt(
                        ProviderKind.ARM64_DISASSEMBLY,
                        ProviderTerminalState.NOT_APPLICABLE,
                        reason,
                        producer,
                        List.of());
        var observation =
                new CodeRuleObservation(
                        rule,
                        CodeRuleObservation.Terminal.NO_INPUT,
                        false,
                        List.of(),
                        List.of(),
                        Optional.empty(),
                        Optional.empty());
        var result =
                new FactResult(
                        FactState.NO_CANDIDATE,
                        false,
                        List.of(),
                        List.of(
                                new FactAttempt.FromProvider(
                                        query,
                                        provider,
                                        FactAttempt.State.UNAVAILABLE,
                                        reason,
                                        Optional.of(observation))),
                        List.of());
        return new ObservationBatch(
                AnalysisRequest.of(query),
                producer,
                provider.kind(),
                List.of(new FactEntry(query, result)),
                List.of(provider),
                List.of());
    }

    /** Wraps a dependency result as a supporting fact for a code observation. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static SupportingFact<?> support(FactQuery query, FactReport report) {
        return new SupportingFact(query, report.result(query));
    }

    /**
     * Prepares one rule and image for cooperative execution with resolved symbol dependencies.
     */
    private static Pending prepare(
            FactQuery<?> query,
            CodeRule rule,
            Arm64Image image,
            FactReport dependencies,
            Aarch64Decoder.Factory factory,
            SemanticCodeSession session) {
        List<SupportingFact<?>> supports = new ArrayList<>();
        Map<String, Long> symbols = new LinkedHashMap<>();
        Set<String> missing = new HashSet<>();
        boolean aligned = false;
        for (var required : required(rule)) {
            SupportingFact<?> item = support(required, dependencies);
            supports.add(item);
            var lookup = (FactQuery.SymbolLookup) required;
            if (item.result().usable()) {
                long address =
                        ((FactValue.AddressValue) item.result().candidates().get(0).value())
                                .value()
                                .toBits();
                if (lookup.addressSpace() == AddressSpace.STATIC_VIRTUAL)
                    aligned = (address & 4095) == 0;
                else symbols.put(lookup.symbolName(), address);
            } else if (lookup.addressSpace() == AddressSpace.TEXT_RELATIVE
                    && item.result().state() == FactState.NO_CANDIDATE
                    && item.result().complete()) missing.add(lookup.symbolName());
        }
        SemanticPatternRuntime.Result evaluated = null;
        SemanticPatternRuntime.Evaluation evaluation = null;
        if (image.endianness() != Endianness.LITTLE || image.declaredImageSize().toBits() < 0)
            evaluated =
                    new SemanticPatternRuntime.Result(
                            List.of(),
                            new CodeSemanticProof(
                                    CodeSemanticProof.Status.UNKNOWN,
                                    new StableCode("code.target_unsupported"),
                                    Optional.empty(),
                                    List.of(),
                                    false,
                                    List.of(),
                                    List.of()),
                            false);
        else
            evaluation = new SemanticPatternRuntime(image, factory, session, symbols, missing, aligned)
                    .start(rule, partial -> {
                        var batch = finish(query, rule, image, dependencies.producer(), supports, partial);
                        var fact = batch.entries().get(0).result();
                        return fact.usable() || fact.state() == FactState.CONFLICT;
                    });
        return new Pending(query, rule, image, dependencies.producer(), List.copyOf(supports),
                evaluation, evaluated);
    }

    private record Scheduled(int index, Pending work) {}

    /** All fields are call-owned; no task or decoder leaves the coordinator thread. */
    private record Pending(FactQuery<?> query, CodeRule rule, Arm64Image image,
                           ExtractorBuildIdentity producer, List<SupportingFact<?>> supports,
                           SemanticPatternRuntime.Evaluation evaluation,
                           SemanticPatternRuntime.Result terminal) {
        ObservationBatch advance() {
            var evaluated = terminal != null ? terminal : evaluation.advance();
            return evaluated == null ? null : finish(query, rule, image, producer, supports, evaluated);
        }
    }

    private static ObservationBatch finish(FactQuery<?> query, CodeRule rule, Arm64Image image,
                                           ExtractorBuildIdentity producer,
                                           List<SupportingFact<?>> supports,
                                           SemanticPatternRuntime.Result evaluated) {
        var proof = evaluated.proof();
        boolean complete =
                proof.coverageClosed() && supports.stream().allMatch(s -> s.result().complete());
        if (complete != proof.coverageClosed()) {
            var retained =
                    proof.witnesses().stream()
                            .filter(w -> !w.predicateValue().equals(Optional.of(false)))
                            .collect(java.util.stream.Collectors.toList());
            proof =
                    new CodeSemanticProof(
                            retained.isEmpty()
                                    ? CodeSemanticProof.Status.UNKNOWN
                                    : CodeSemanticProof.Status.SATISFIED,
                            new StableCode("code.symbol_dependency_unavailable"),
                            retained.isEmpty() ? Optional.empty() : proof.byteOffset(),
                            proof.returnSites(),
                            false,
                            retained,
                            proof.obligations());
        }
        return observation(
                query,
                rule,
                image,
                producer,
                evaluated.instructions(),
                supports,
                proof,
                evaluated.failed());
    }

    /**
     * Converts a semantic proof and its supporting facts into the provider observation, evidence
     * candidates, and terminal fact state.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch observation(
            FactQuery query,
            CodeRule rule,
            Arm64Image image,
            ExtractorBuildIdentity producer,
            List<CodeWordRecord> instructions,
            List<SupportingFact<?>> supports,
            CodeSemanticProof proof,
            boolean failed) {
        var provider =
                new ProviderAttempt(
                        ProviderKind.ARM64_DISASSEMBLY,
                        failed ? ProviderTerminalState.FAILED : ProviderTerminalState.COMPLETED,
                        proof.reason(),
                        producer,
                        List.of());
        var origin = image.origin();
        var source =
                new SourceAttempt(
                        query.scope(),
                        origin.sourceKind(),
                        origin.format(),
                        SourceState.READY,
                        proof.reason(),
                        UInt64.fromBits(image.size()),
                        provider);
        var terminal =
                failed
                        ? CodeRuleObservation.Terminal.FAILED
                        : !proof.witnesses().isEmpty()
                                ? CodeRuleObservation.Terminal.MATCH
                                : proof.coverageClosed()
                                        ? CodeRuleObservation.Terminal.NO_MATCH
                                        : CodeRuleObservation.Terminal.INCOMPLETE;
        var observation =
                new CodeRuleObservation(
                        rule,
                        terminal,
                        proof.coverageClosed(),
                        instructions,
                        supports,
                        Optional.of(
                                new CodeAddressMapping.LinuxImage(
                                        origin, UInt64.fromBits(image.size()))),
                        Optional.of(proof));
        Map<FactValue, List<Integer>> selections = new LinkedHashMap<>();
        for (int i = 0; i < proof.witnesses().size(); i++) {
            var witness = proof.witnesses().get(i);
            FactValue value =
                    rule instanceof MemberOffsetRule member
                            ? new FactValue.OffsetValue(
                                    witness.offsetBindings().get(member.output()),
                                    OffsetBase.STRUCT_MEMBER)
                            : new FactValue.FlagValue(witness.predicateValue().orElseThrow());
            selections.computeIfAbsent(value, ignored -> new ArrayList<>()).add(i);
        }
        List<ValueCandidate<FactValue>> candidates = new ArrayList<>();
        var method = EvidenceMethod.forQuery(ProviderKind.ARM64_DISASSEMBLY, query);
        for (var selection : selections.entrySet()) {
            List<FactEvidence> evidence = new ArrayList<>();
            for (int witnessIndex : selection.getValue())
                evidence.add(new CandidateEvidence(
                                    query.factKind(),
                                    method,
                                    source,
                                    new EvidenceLocation.Derived(
                                            rule instanceof CodePredicateRule
                                                    ? "code.predicate"
                                                    : "code.member_offset"),
                                    List.of(),
                                    Optional.of(observation),
                                    Optional.of(new CodeWitnessSelection(List.of(witnessIndex)))));
            candidates.add(
                    new ValueCandidate<>(
                            selection.getKey(),
                            EvidenceIndependence.level(evidence),
                            EvidenceIndependence.satisfies(query, evidence),
                            evidence));
        }
        var state =
                failed
                        ? FactState.FAILED
                        : candidates.size() > 1
                                ? FactState.CONFLICT
                                : candidates.isEmpty() ? FactState.NO_CANDIDATE : FactState.VALUE;
        var result =
                new FactResult(
                        state,
                        proof.coverageClosed(),
                        candidates,
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        failed
                                                ? FactAttempt.State.FAILED
                                                : !candidates.isEmpty()
                                                        ? FactAttempt.State.CANDIDATE
                                                        : proof.coverageClosed()
                                                                ? FactAttempt.State.MISS
                                                                : FactAttempt.State.UNAVAILABLE,
                                        proof.reason(),
                                        Optional.empty(),
                                        Optional.of(observation))),
                        List.of(),
                        supports);
        return new ObservationBatch(
                AnalysisRequest.of(query),
                producer,
                provider.kind(),
                List.of(new FactEntry(query, result)),
                List.of(provider),
                List.of(source));
    }

    /** Closes a decoder and preserves cleanup failures alongside any primary failure. */
    static void closeDecoder(Aarch64Decoder decoder, Throwable primary) {
        Throwable cleanup = null;
        try {
            if (decoder.close() instanceof Aarch64Decoder.CloseResult.Failed)
                cleanup = new IllegalStateException("code.cleanup_failed");
        } catch (RuntimeException | Error failure) {
            cleanup = failure;
        }
        if (cleanup == null) return;
        if (primary instanceof Error
                && !(cleanup instanceof VirtualMachineError
                        && !(primary instanceof VirtualMachineError))) {
            if (primary != cleanup) primary.addSuppressed(cleanup);
            return;
        }
        if (cleanup instanceof Error fatal) {
            if (primary != null && primary != fatal) fatal.addSuppressed(primary);
            throw fatal;
        }
        var failure =
                new AnalyzerOutcomeException(
                        new ExtractionOutcome.Failed<>(
                                FailureStage.CLEANUP,
                                new ExtractionFailure(
                                        new StableCode("cleanup.failed"),
                                        new StableCode("code.cleanup_failed"))));
        failure.addSuppressed(cleanup);
        if (primary != null && primary != cleanup) failure.addSuppressed(primary);
        throw failure;
    }
}
