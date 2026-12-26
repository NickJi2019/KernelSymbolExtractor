/*
 * Provides shared code-rule fixtures for tests.
 */

package io.github.nickji2019.kernelsymbolextractor.testing;

import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.Guard.*;
import java.util.List;

/** Holds factories for commonly used code-rule sets. */
public final class CodeRuleFixtures {
    /** Prevents construction of the code-rule fixture utility class. */
    private CodeRuleFixtures() {}

    /** Returns the existing code rules used by test fixtures. */
    public static CodeRuleSet existingRules() {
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
}
