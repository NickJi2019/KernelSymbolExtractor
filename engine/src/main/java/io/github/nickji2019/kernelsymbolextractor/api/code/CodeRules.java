package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Optional;

/** Factories for immutable member rules. Built-in rules use the same AST as caller rules. */
public final class CodeRules {
    private CodeRules() {}
    public static CodePredicateRule codePredicate(String key, RulePattern pattern) {
        return new CodePredicateRule(new PredicateTarget(key), pattern, Optional.empty());
    }
    /** Existing PRIO and packed PID/TGID relations, represented by ordinary caller-visible AST nodes. */
    public static CodeRuleSet builtin() {
        var prio = CodePatterns.offset("prio");
        var pid = CodePatterns.offset("pid");
        var tgid = CodePatterns.offset("tgid");
        var packed = CodePatterns.bitOr(CodePatterns.signExtend64(CodePatterns.load32(pid)),
                CodePatterns.shiftLeft(CodePatterns.zeroExtend64(CodePatterns.load32(tgid)), 32));
        var relation = CodePatterns.allOf(CodePatterns.returnsAll(CodePatterns.scope("bpf_get_current_pid_tgid"),
                CodeRoot.SystemRegister.SP_EL0,
                CodePatterns.caseOf(RulePattern.Guard.ROOT_ZERO, CodePatterns.bits64(-22)),
                CodePatterns.caseOf(RulePattern.Guard.ROOT_NONZERO, packed)), CodePatterns.differentOffsets(pid, tgid));
        return new CodeRuleSet(List.of(
                memberOffset("task_struct", "prio", prio, CodePatterns.returnsAll(CodePatterns.scope("task_prio"),
                        CodePatterns.argument(0), CodePatterns.subtract(CodePatterns.load32(prio), CodePatterns.u32(100)))),
                memberOffset("task_struct", "pid", pid, relation),
                memberOffset("task_struct", "tgid", tgid, relation)));
    }
    public static MemberOffsetRule memberOffset(String type, String member, OffsetVariable output, RulePattern pattern) {
        return memberOffset(type, List.of(ModelSupport.require(member, "member")), output, pattern);
    }
    public static MemberOffsetRule memberOffset(String type, List<String> path, OffsetVariable output, RulePattern pattern) {
        return new MemberOffsetRule(new MemberTarget(type, path), pattern, Optional.empty(), output);
    }
}
