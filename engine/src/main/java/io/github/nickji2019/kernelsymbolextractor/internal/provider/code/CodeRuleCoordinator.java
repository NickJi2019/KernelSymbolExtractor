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

/** Schedules declared relations against prepared input and returns ordinary ledger observations. */
public final class CodeRuleCoordinator {
    /** Prevents construction of this static coordinator. */
    private CodeRuleCoordinator() {}

    /**
     * Evaluates applicable rules against prepared ARM64 images and returns their observation
     * batches, closing the shared semantic session before returning.
     */
    public static List<ObservationBatch> collect(
            List<CodeRuleDemand> demands,
            List<KernelResource> resources,
            FactReport dependencies,
            PreparedResourcesAccess.CallBorrow borrow) {
        List<ObservationBatch> batches = new ArrayList<>();
        ArrayDeque<Scheduled> pending = new ArrayDeque<>();
        SemanticCodeSession session = new SemanticCodeSession(borrow);
        Throwable primary = null;
        Aarch64Decoder.Factory factory = null;
        try {
            for (var demand : demands) {
                var query = demand.query();
                if (!query.providers().allows(ProviderKind.ARM64_DISASSEMBLY)) continue;
                if (demand.matches().isEmpty()) {
                    batches.add(unsupported(query, dependencies.producer()));
                    continue;
                }
                for (var match : demand.matches()) {
                    var rule = match.rule();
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
                                prepare(query, rule, image, match.lookups(), dependencies, factory, session)));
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
            List<FactQuery<?>> lookups,
            FactReport dependencies,
            Aarch64Decoder.Factory factory,
            SemanticCodeSession session) {
        List<SupportingFact<?>> supports = new ArrayList<>();
        Map<String, Long> symbols = new LinkedHashMap<>();
        Set<String> missing = new HashSet<>();
        boolean aligned = false;
        for (var required : lookups) {
            var lookup = (FactQuery.SymbolLookup) required;
            // Each observation owns its support query identity in the serialized report.
            var observation = FactQuery.symbol(lookup.symbolName(), lookup.addressSpace(), ProviderKind.SYMBOL);
            SupportingFact<?> item = support(observation, dependencies);
            supports.add(item);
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
