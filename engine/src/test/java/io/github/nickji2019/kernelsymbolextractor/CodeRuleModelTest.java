/*
 * Checks construction and validation rules for code-rule expressions, relations, and outputs.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.Guard.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises validation of code-rule relations, expressions, and result cases. */
class CodeRuleModelTest {
    /** Checks that predicate rules can use ordinary relations without binding an offset output. */
    @Test
    void predicateUsesOrdinaryRelationsWithoutRequiringOffsetBinding() {
        var event =
                exists(scope("remove_waiter"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
        var rule = codePredicate("remove_waiter.reads_sp_el0", event);
        assertTrue(
                rule.target()
                        .matches(
                                io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
                                        .codePredicate("remove_waiter.reads_sp_el0")));
        assertFalse(
                rule.target()
                        .matches(
                                io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery
                                        .codePredicate("other")));
        assertEquals(Set.of(), RulePattern.boundVariables(event));
        assertThrows(
                ModelConstructionException.class, () -> memberOffset("t", "x", offset("x"), event));
        assertDoesNotThrow(
                () -> codePredicate("constant", returnsAll(scope("f"), argument(0), u32(0))));
        assertThrows(
                ModelConstructionException.class,
                () -> codePredicate("filter", differentOffsets(offset("a"), offset("b"))));
        assertThrows(ModelConstructionException.class, () -> codePredicate("", event));
        assertThrows(ModelConstructionException.class, () -> systemRegisterRead(null));
    }

    static CodeRuleSet existingRules() {
        var prio = offset("prio");
        var pid = offset("pid");
        var tgid = offset("tgid");
        var packed = bitOr(signExtend64(load32(pid)), shiftLeft(zeroExtend64(load32(tgid)), 32));
        var relation =
                allOf(
                        returnsAll(
                                scope("bpf_get_current_pid_tgid"),
                                CodeRoot.SystemRegister.SP_EL0,
                                caseOf(ROOT_ZERO, bits64(-22)),
                                caseOf(ROOT_NONZERO, packed)),
                        differentOffsets(pid, tgid));
        return new CodeRuleSet(
                List.of(
                        memberOffset(
                                "task_struct",
                                "prio",
                                prio,
                                returnsAll(
                                        scope("task_prio"),
                                        argument(0),
                                        subtract(load32(prio), u32(100)))),
                        memberOffset("task_struct", "pid", pid, relation),
                        memberOffset("task_struct", "tgid", tgid, relation)));
    }

    /** Creates a rule pattern that relates an offset variable to the configured field. */
    private RulePattern relation(OffsetVariable variable) {
        return returnsAll(scope("host"), argument(0), load32(variable));
    }

    /**
     * Checks that Java priority and packed rules declare outputs and share the intended relation.
     */
    @Test
    void javaPrioAndPackedRulesHaveExplicitOutputsAndOneSharedRelation() {
        var rules = existingRules().rules();
        assertEquals(
                List.of("prio", "pid", "tgid"),
                rules.stream().map(r -> ((MemberOffsetRule) r).output().name()).toList());
        assertSame(rules.get(1).pattern(), rules.get(2).pattern());
        assertEquals(
                Set.of(offset("pid"), offset("tgid")),
                RulePattern.boundVariables(rules.get(1).pattern()));
    }

    /** Checks that an any-branch cannot reuse bindings introduced only in another branch. */
    @Test
    void anyCannotBorrowBindingsFromAnotherBranch() {
        var pid = offset("pid");
        var tgid = offset("tgid");
        assertThrows(
                ModelConstructionException.class,
                () ->
                        memberOffset(
                                "task_struct", "pid", pid, anyOf(relation(pid), relation(tgid))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        memberOffset(
                                "task_struct",
                                "pid",
                                pid,
                                allOf(
                                        anyOf(relation(pid), relation(tgid)),
                                        differentOffsets(pid, tgid))));
    }

    /** Checks that mandatory outer relations can provide bindings to alternatives and filters. */
    @Test
    void mandatoryOuterRelationsCanSupplyAnyBranchesAndFilters() {
        var pid = offset("pid");
        var tgid = offset("tgid");
        var composed =
                allOf(
                        anyOf(relation(pid), relation(tgid)),
                        relation(pid),
                        relation(tgid),
                        differentOffsets(pid, tgid));
        assertDoesNotThrow(() -> memberOffset("task_struct", "pid", pid, composed));
        assertDoesNotThrow(
                () ->
                        memberOffset(
                                "task_struct",
                                "pid",
                                pid,
                                allOf(
                                        relation(pid),
                                        relation(tgid),
                                        anyOf(differentOffsets(pid, tgid), relation(pid)))));
    }

    /**
     * Checks that filters cannot introduce outputs or access bindings private to sibling
     * alternatives.
     */
    @Test
    void filtersCannotCreateOutputOrBorrowSiblingAlternativePrivateBinding() {
        var a = offset("a");
        var b = offset("b");
        assertThrows(
                ModelConstructionException.class,
                () -> memberOffset("t", "a", a, differentOffsets(a, b)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        memberOffset(
                                "t",
                                "a",
                                a,
                                allOf(relation(a), anyOf(relation(b), differentOffsets(a, b)))));
    }

    /** Checks acceptance of constant return cases and rejection of constant-only member rules. */
    @Test
    void constantReturnCaseIsAllowedButConstantOnlyMemberIsNot() {
        var a = offset("a");
        assertDoesNotThrow(
                () ->
                        memberOffset(
                                "t",
                                "a",
                                a,
                                returnsAll(
                                        scope("f"),
                                        argument(0),
                                        caseOf(ROOT_ZERO, u32(0)),
                                        caseOf(ROOT_NONZERO, load32(a)))));
        assertThrows(
                ModelConstructionException.class,
                () -> memberOffset("t", "a", a, returnsAll(scope("f"), argument(0), u32(0))));
    }

    /** Checks rejection of duplicate, mixed, and width-mismatched return cases. */
    @Test
    void duplicateMixedAndWidthMismatchedReturnCasesAreRejected() {
        assertThrows(
                ModelConstructionException.class,
                () ->
                        returnsAll(
                                scope("f"),
                                argument(0),
                                caseOf(ALWAYS, u32(0)),
                                caseOf(ROOT_ZERO, u32(0))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        returnsAll(
                                scope("f"),
                                argument(0),
                                caseOf(ROOT_ZERO, u32(0)),
                                caseOf(ROOT_ZERO, u32(0))));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        returnsAll(
                                scope("f"),
                                argument(0),
                                caseOf(ROOT_ZERO, u32(0)),
                                caseOf(ROOT_NONZERO, bits64(0))));
    }

    /** Checks that bit-vector operations reject implicit width changes and invalid shifts. */
    @Test
    void bitvectorsRejectImplicitWidthChangesAndInvalidShift() {
        assertThrows(ModelConstructionException.class, () -> subtract(u32(1), bits64(1)));
        assertThrows(ModelConstructionException.class, () -> u32(-1));
        assertThrows(ModelConstructionException.class, () -> u32(0x100000000L));
        assertThrows(ModelConstructionException.class, () -> shiftLeft(u32(1), 32));
        assertThrows(ModelConstructionException.class, () -> signExtend64(bits64(1)));
        assertEquals(-22, bits64(-22).bits());
        assertEquals(0xffffffffL, u32(0xffffffffL).bits());
    }

    /** Checks that expression and relation bounds are enforced before rule execution. */
    @Test
    void expressionAndRelationLimitsAreEnforcedBeforeExecution() {
        CodeExpression expression = load32(offset("x"));
        for (int i = 0; i < 15; i++) expression = subtract(expression, u32(1));
        CodeExpression limit = expression;
        assertThrows(ModelConstructionException.class, () -> subtract(limit, u32(1)));
        RulePattern chain = relation(offset("x"));
        for (int i = 0; i < 8; i++) chain = allOf(chain);
        RulePattern last = chain;
        assertThrows(ModelConstructionException.class, () -> allOf(last));
        assertThrows(ModelConstructionException.class, CodePatterns::allOf);
        assertThrows(ModelConstructionException.class, CodePatterns::anyOf);
        List<RulePattern> variables = new ArrayList<>();
        for (int i = 0; i < 16; i++) variables.add(relation(offset("v" + i)));
        assertDoesNotThrow(() -> new RulePattern.All(variables));
        variables.add(relation(offset("v16")));
        assertThrows(ModelConstructionException.class, () -> new RulePattern.All(variables));
    }

    /** Checks that rule roots and callees are explicit and bounded. */
    @Test
    void rootsAndCalleesAreBoundedAndExplicit() {
        assertThrows(ModelConstructionException.class, () -> argument(8));
        assertThrows(ModelConstructionException.class, () -> scope("f", "g", "g"));
        assertThrows(ModelConstructionException.class, () -> scope(""));
        assertThrows(ModelConstructionException.class, () -> pointerLoad(argument(0), -1));
        assertNotEquals(globalAddress("g"), pointerLoad(globalAddress("g"), 0));
    }

    /** Checks that rule and relation collections are snapshotted at construction. */
    @Test
    void rulesAndRelationsSnapshotCallerCollections() {
        List<RulePattern> clauses = new ArrayList<>(List.of(relation(offset("x"))));
        var all = new RulePattern.All(clauses);
        clauses.clear();
        List<CodeRule> rules = new ArrayList<>(List.of(memberOffset("t", "x", offset("x"), all)));
        var set = new CodeRuleSet(rules);
        rules.clear();
        assertEquals(1, set.rules().size());
        assertEquals(1, all.children().size());
        assertThrows(UnsupportedOperationException.class, () -> set.rules().clear());
        assertThrows(UnsupportedOperationException.class, () -> all.children().clear());
    }

    /**
     * Checks that evidence from separate sources remains separate instead of becoming implicit
     * votes.
     */
    @Test
    void multipleSourcesStaySeparateRulesWithoutInventingVotes() {
        var x = offset("prio");
        var value = subtract(load32(x), u32(100));
        var rules =
                new CodeRuleSet(
                        List.of(
                                memberOffset(
                                        "task_struct",
                                        "prio",
                                        x,
                                        returnsAll(scope("task_prio"), argument(0), value)),
                                memberOffset(
                                        "task_struct",
                                        "prio",
                                        x,
                                        callArgument(
                                                scope("caller", "task_prio"),
                                                argument(0),
                                                "sink",
                                                0,
                                                value)),
                                memberOffset(
                                        "task_struct",
                                        "prio",
                                        x,
                                        valueAt(
                                                scope("inline"),
                                                argument(1),
                                                RulePattern.UseKind.SUBTRACT_RESULT,
                                                value))));
        assertEquals(3, rules.rules().size());
        assertEquals(
                1,
                new CodeRuleSet(List.of(rules.rules().get(0), rules.rules().get(0)))
                        .rules()
                        .size());
    }
}
