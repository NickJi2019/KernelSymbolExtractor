package example;

import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import java.util.List;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodeRoot.SystemRegister.SP_EL0;

/** Research relations for Android 5.10 ARM64; no built-in or cross-version guarantee. */
public final class AddressTaskRules {
    private AddressTaskRules() {
    }

    public static CodeRuleSet create() {
        var comm = offset("comm");
        var normal = offset("normal_prio");
        var tasks = offset("tasks");
        var priority = read32(addressOf(SP_EL0, normal));
        var initial = rootValue(globalAddress("init_task"));
        return new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "comm", comm,
                                guarded(SP_EL0, RulePattern.Guard.ROOT_NONZERO,
                                        callArguments(scope("bpf_get_current_comm"), "strncpy",
                                                callInput(0, rootValue(argument(0))),
                                                callInput(1, addressOf(SP_EL0, comm)),
                                                callInput(2,
                                                        bitAnd(rootValue(argument(1)),
                                                                bits64(0xffffffffL)))))),
                        CodeRules.memberOffset("task_struct", "normal_prio", normal,
                                store(scope("queue_me"), rootValue(argument(0)),
                                        select(compare(CodeCondition.Operator.SIGNED_LESS, priority,
                                                       u32(100)),
                                                priority, u32(100)))),
                        CodeRules.memberOffset("task_struct", "tasks", tasks,
                                compareAt(scope("show_state_filter"),
                                        compare(CodeCondition.Operator.EQUAL,
                                                subtract(read64(add(initial, offsetValue(tasks))),
                                                        offsetValue(tasks)),
                                                initial)))));
    }

    /** First per-CPU cfs_rq array read, restricted to TASK_SET_GROUP (X1 == 0). */
    public static CodeRuleSet taskGroupArray() {
        var group = offset("sched_task_group");
        var cfs = offset("group_cfs_rq");
        var cpu = offset("task_cpu");
        var taskGroup = read64(addressOf(argument(0), group));
        var array = read64(add(taskGroup, offsetValue(cfs)));
        var index = shiftLeft(zeroExtend64(read32(addressOf(argument(0), cpu))), 3);
        return new CodeRuleSet(List.of(CodeRules.memberOffset(
                "task_struct", "sched_task_group", group,
                guarded(argument(1), RulePattern.Guard.ROOT_ZERO,
                        valueAt(scope("task_change_group_fair"), argument(0),
                                RulePattern.UseKind.LOAD_RESULT, read64(add(array, index)))))));
    }

    /** Inline PI check before scheduling, in the nonzero-state/non-worker domain. */
    public static CodeRuleSet piBlockedSchedule() {
        var blocked = offset("pi_blocked_on");
        var stateOffset = offset("task_state");
        var flagsOffset = offset("task_flags");
        var state = capture("state", ScalarWidth.U64);
        var flags = capture("flags", ScalarWidth.U32);
        var sc = scope("schedule.cfi_jt");
        var relation = captureValue(sc, state, RulePattern.UseKind.LOAD_RESULT,
                read64(addressOf(SP_EL0, stateOffset)),
                compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(state), bits64(0)),
                captureValue(sc, flags, RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(SP_EL0, flagsOffset)),
                        compare(CodeCondition.Operator.EQUAL,
                                bitAnd(capturedValue(flags), u32(0x30)), u32(0)),
                        compareAt(sc, compare(CodeCondition.Operator.EQUAL,
                                read64(addressOf(SP_EL0, blocked)), bits64(0)))));
        return new CodeRuleSet(List.of(CodeRules.memberOffset(
                "task_struct", "pi_blocked_on", blocked, relation)));
    }

}
