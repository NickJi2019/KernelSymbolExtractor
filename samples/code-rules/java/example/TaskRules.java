/*
 * Demonstrates caller-owned PRIO and PID/TGID rules using the public AST builders.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.api.code.*;

import java.util.List;

/**
 * Android 5.10 ARM64 example rules, not broadly validated and temporarily excluded from builtin.
 * Callers must explicitly choose and supply this set.
 */
public final class TaskRules {
    /** Prevents construction of this static rule factory. */
    private TaskRules() {}

    /** Returns the three existing member-offset example rules. */
    public static CodeRuleSet create() {
        var prio = CodePatterns.offset("prio");
        var pid = CodePatterns.offset("pid");
        var tgid = CodePatterns.offset("tgid");
        var packed =
                CodePatterns.bitOr(
                        CodePatterns.signExtend64(CodePatterns.load32(pid)),
                        CodePatterns.shiftLeft(
                                CodePatterns.zeroExtend64(CodePatterns.load32(tgid)), 32));
        var relation =
                CodePatterns.allOf(
                        CodePatterns.returnsAll(
                                CodePatterns.scope("bpf_get_current_pid_tgid"),
                                CodeRoot.SystemRegister.SP_EL0,
                                CodePatterns.caseOf(
                                        RulePattern.Guard.ROOT_ZERO, CodePatterns.bits64(-22)),
                                CodePatterns.caseOf(RulePattern.Guard.ROOT_NONZERO, packed)),
                        CodePatterns.differentOffsets(pid, tgid));
        return new CodeRuleSet(
                List.of(
                        CodeRules.memberOffset(
                                "task_struct",
                                "prio",
                                prio,
                                CodePatterns.returnsAll(
                                        CodePatterns.scope("task_prio"),
                                        CodePatterns.argument(0),
                                        CodePatterns.subtract(
                                                CodePatterns.load32(prio), CodePatterns.u32(100)))),
                        CodeRules.memberOffset("task_struct", "pid", pid, relation),
                        CodeRules.memberOffset("task_struct", "tgid", tgid, relation)));
    }
}
