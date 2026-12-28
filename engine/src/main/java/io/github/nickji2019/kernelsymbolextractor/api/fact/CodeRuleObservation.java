/*
 * Records the status, evidence, and selected witness for one code-rule evaluation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAddressMapping;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePredicateRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticProof;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWitnessSelection;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberOffsetRule;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/**
 * Complete attempt record shared by all candidate witness selections from this rule.
 *
 * @param rule code rule being observed
 * @param terminal terminal outcome of the rule evaluation
 * @param complete whether analysis covered the full scope and all supporting facts are complete
 * @param instructions instruction records
 * @param dependencies facts consulted while evaluating the rule
 * @param mapping correspondence between instruction addresses and input bytes, when available
 * @param semanticProof optional proof of the rule semantics
 */
public record CodeRuleObservation(
        CodeRule rule,
        Terminal terminal,
        boolean complete,
        List<CodeWordRecord> instructions,
        List<SupportingFact<?>> dependencies,
        Optional<CodeAddressMapping> mapping,
        Optional<CodeSemanticProof> semanticProof) {
    /** Identifies the terminal outcome of code-rule evaluation. */
    public enum Terminal {
        /** The code rule matched and produced its result. */
        MATCH,
        /** The analyzed code was sufficient to establish that the rule does not match. */
        NO_MATCH,
        /**
         * The analysis could not close its domain, so it could not establish a match or non-match.
         */
        INCOMPLETE,
        /** Code-rule evaluation terminated with a failure. */
        FAILED,
        /** No code input was available for rule evaluation. */
        NO_INPUT,
        /** The provider cannot evaluate this rule or query. */
        UNSUPPORTED
    }

    /** Validates a code-rule observation's terminal state and associated proof data. */
    public CodeRuleObservation {
        ModelSupport.require(rule, "rule");
        ModelSupport.require(terminal, "terminal");
        instructions = ModelSupport.copyList(instructions, "instructions");
        dependencies = ModelSupport.copyList(dependencies, "dependencies");
        ModelSupport.require(mapping, "mapping");
        ModelSupport.require(semanticProof, "semanticProof");
        Set<UInt64> pcs = new HashSet<>();
        if (instructions.size() > 4096) invalid();
        for (var word : instructions)
            if (!pcs.add(word.textRelativePc()) || mapping.isEmpty() || !mapping.get().maps(word))
                invalid();
        if (complete
                && (terminal != Terminal.MATCH && terminal != Terminal.NO_MATCH
                        || dependencies.stream().anyMatch(s -> !s.result().complete()))) invalid();
        if (semanticProof.isPresent()) {
            var proof = semanticProof.get();
            if (mapping.isEmpty()
                    || !pcs.containsAll(proof.returnSites())
                    || complete != proof.coverageClosed()
                    || proof.status() == CodeSemanticProof.Status.SATISFIED
                            && terminal != Terminal.MATCH
                    || proof.status() == CodeSemanticProof.Status.REFUTED
                            && terminal
                                    != (rule instanceof CodePredicateRule
                                            ? Terminal.MATCH
                                            : Terminal.NO_MATCH)
                    || proof.status() == CodeSemanticProof.Status.UNKNOWN
                            && terminal != Terminal.INCOMPLETE
                            && terminal != Terminal.FAILED) invalid();
            if (rule instanceof MemberOffsetRule member) {
                Set<UInt64> values = new LinkedHashSet<>();
                for (var witness : proof.witnesses()) {
                    if (!pcs.containsAll(witness.physicalSites())
                            || witness.predicateValue().isPresent()
                            || !witness.offsetBindings().containsKey(member.output())) invalid();
                    values.add(witness.offsetBindings().get(member.output()));
                }
                Optional<UInt64> projected =
                        values.size() == 1
                                ? Optional.of(values.iterator().next())
                                : Optional.empty();
                if (!proof.byteOffset().equals(projected)) invalid();
            } else {
                if (proof.byteOffset().isPresent()) invalid();
                if (proof.status() == CodeSemanticProof.Status.REFUTED
                        && (proof.witnesses().isEmpty()
                                || instructions.isEmpty()
                                || proof.obligations().isEmpty())) invalid();
                for (var witness : proof.witnesses()) {
                    if (!pcs.containsAll(witness.physicalSites())
                            || witness.predicateValue().isEmpty()) invalid();
                    if (!witness.predicateValue().get()
                            && (!complete || !witness.physicalSites().containsAll(pcs))) invalid();
                }
            }
        } else if (terminal == Terminal.MATCH || terminal == Terminal.NO_MATCH) invalid();
    }

    /** Checks that proof evidence agrees with the selected witness policy. */
    void validateEvidence(FactKind kind, CodeWitnessSelection selection) {
        FactKind expected =
                rule instanceof CodePredicateRule
                        ? FactKind.CODE_PREDICATE
                        : FactKind.MEMBER_OFFSET;
        if (kind != expected
                || terminal != Terminal.MATCH
                || semanticProof.isEmpty()
                || selection.witnessIndexes().stream()
                        .anyMatch(index -> index >= semanticProof.get().witnesses().size())) {
            invalid("codeEvidence");
        }
    }

    /** Checks that a candidate value is justified by this observation for the requested query. */
    void validateCandidate(FactQuery<?> query, FactValue value, CodeWitnessSelection selection) {
        if (!query.matchesCodeTarget(rule.target())) invalid("codeTarget");
        var witnesses = semanticProof.orElseThrow().witnesses();
        List<Integer> selected = new ArrayList<>();
        if (rule instanceof MemberOffsetRule member
                && value instanceof FactValue.OffsetValue offset) {
            if (offset.offsetBase() != OffsetBase.STRUCT_MEMBER) invalid("codeOffsetBase");
            for (int i = 0; i < witnesses.size(); i++) {
                if (offset.value().equals(witnesses.get(i).offsetBindings().get(member.output()))) {
                    selected.add(i);
                }
            }
        } else if (rule instanceof CodePredicateRule && value instanceof FactValue.FlagValue flag) {
            for (int i = 0; i < witnesses.size(); i++) {
                if (witnesses.get(i).predicateValue().equals(Optional.of(flag.value()))) {
                    selected.add(i);
                }
            }
        } else {
            invalid("codeTarget");
        }
        if (!selected.containsAll(selection.witnessIndexes())) invalid("codeSelection");
    }

    /** Throws an invalid-model exception naming the offending field. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /** Throws the standard invalid-observation construction exception. */
    private static void invalid() {
        invalid("codeObservation");
    }
}
