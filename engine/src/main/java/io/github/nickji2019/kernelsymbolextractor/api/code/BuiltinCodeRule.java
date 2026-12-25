package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Set;

/** Structured description of a specialized Image proof whose evaluator owns the declared gates. */
public record BuiltinCodeRule(CodeMemberRelationId relation) implements CodeRule {
    public BuiltinCodeRule { ModelSupport.require(relation, "relation"); }
    @Override public MemberTarget target() {
        return new MemberTarget("task_struct", List.of(relation.name().toLowerCase(java.util.Locale.ROOT)));
    }
    public List<CodeFunctionRequirement> functions() {
        return switch (relation) {
            case CRED -> List.of(function("commit_creds"), function("prepare_creds"));
            case REAL_CRED -> List.of(function("get_task_cred"));
            case PID, TGID -> List.of(function("bpf_get_current_pid_tgid"));
            case PRIO -> List.of(function("task_prio"));
            case SECCOMP -> List.of(function("prctl_get_seccomp"));
            case COMM -> List.of(function("bpf_get_current_comm"),
                    new CodeFunctionRequirement("TARGET", Set.of("strscpy_pad", "strncpy")));
            case PI_WAITERS -> List.of(function("rt_mutex_dequeue_pi"),
                    new CodeFunctionRequirement("TARGET", Set.of("rb_erase")));
            case NORMAL_PRIO, PI_TOP_TASK -> List.of(function("rt_mutex_setprio"));
            case PI_BLOCKED_ON -> List.of(function("task_blocks_on_rt_mutex"));
            case PI_LOCK -> List.of(function("rt_mutex_adjust_prio_chain"));
            case SCHED_TASK_GROUP -> List.of(function("sched_change_group"));
            case TASKS -> List.of(function("__unhash_process"));
            case ATOMIC_FLAGS -> List.of(function("copy_seccomp"));
        };
    }
    public BuiltinCodeProof proof() {
        return switch (relation) {
            case CRED -> BuiltinCodeProof.CREDENTIAL_READ_AND_RELEASE_STORE_PAIR;
            case REAL_CRED -> BuiltinCodeProof.ACQUIRE_POINTER_LOAD_RETURN;
            case PID -> BuiltinCodeProof.PACKED_SIGNED_LOW_HALF_RETURN;
            case TGID -> BuiltinCodeProof.PACKED_ZERO_EXTENDED_HIGH_HALF_RETURN;
            case PRIO -> BuiltinCodeProof.ENTRY_ARGUMENT_WORD_LOAD_SUBTRACT_RETURN;
            case SECCOMP -> BuiltinCodeProof.CURRENT_TASK_WORD_LOAD_RETURN;
            case COMM -> BuiltinCodeProof.CURRENT_TASK_COPY_DESTINATION;
            case PI_WAITERS -> BuiltinCodeProof.ENTRY_ARGUMENT_RBTREE_ROOT_ADDRESS;
            case NORMAL_PRIO -> BuiltinCodeProof.ENTRY_ARGUMENT_WORD_LOAD_TO_TASK_STORE;
            case PI_BLOCKED_ON -> BuiltinCodeProof.ENTRY_ARGUMENT_WAITER_TO_DIRECT_TASK_STORE;
            case PI_LOCK -> BuiltinCodeProof.ENTRY_ARGUMENT_ATOMIC_LOCK_ADDRESS;
            case PI_TOP_TASK -> BuiltinCodeProof.ENTRY_ARGUMENT_POINTER_TO_TASK_STORE;
            case SCHED_TASK_GROUP -> BuiltinCodeProof.UNIQUE_TASK_GROUP_POINTER_STORE;
            case TASKS -> BuiltinCodeProof.ORDERED_SAME_PATH_LIST_DELETE;
            case ATOMIC_FLAGS -> BuiltinCodeProof.CURRENT_TASK_EXCLUSIVE_ATOMIC_FLAGS_UPDATE;
        };
    }
    public Set<CodeProofObligation> obligations() {
        java.util.EnumSet<CodeProofObligation> result = java.util.EnumSet.of(
                CodeProofObligation.RAW_TYPED_PARITY, CodeProofObligation.REACHABLE_CONTROL_FLOW,
                CodeProofObligation.VALUE_LINEAGE);
        switch (relation) {
            case CRED -> result.add(CodeProofObligation.PAIRED_FUNCTION_AGREEMENT);
            case REAL_CRED, PRIO, SECCOMP -> result.add(CodeProofObligation.ALL_NORMAL_RETURNS);
            case PID, TGID -> { result.add(CodeProofObligation.ALL_NORMAL_RETURNS); result.add(CodeProofObligation.PACKED_PEER_CORROBORATION); }
            case COMM, PI_WAITERS -> result.add(CodeProofObligation.TARGET_SYMBOL_BINDING);
            case NORMAL_PRIO, PI_TOP_TASK, PI_BLOCKED_ON, SCHED_TASK_GROUP -> { result.add(CodeProofObligation.UNIQUE_PHYSICAL_SITE); result.add(CodeProofObligation.NO_UNKNOWN_WRITES); }
            case PI_LOCK -> result.add(CodeProofObligation.UNIQUE_PHYSICAL_SITE);
            case TASKS -> result.add(CodeProofObligation.SAME_PATH_ORDER);
            case ATOMIC_FLAGS -> result.add(CodeProofObligation.EXCLUSIVE_RETRY_COHERENCE);
        }
        return java.util.Collections.unmodifiableSet(result);
    }
    private static CodeFunctionRequirement function(String name) {
        return new CodeFunctionRequirement(name, Set.of(name));
    }
}
