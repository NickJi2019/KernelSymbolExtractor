package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** Factories for immutable rule descriptions; construction performs no I/O. */
public final class CodeRules {
    private CodeRules() {}
    private static final CodeRuleSet BUILTIN = new CodeRuleSet(List.of(CodeMemberRelationId.ATOMIC_FLAGS, CodeMemberRelationId.TASKS, CodeMemberRelationId.PI_TOP_TASK, CodeMemberRelationId.SCHED_TASK_GROUP, CodeMemberRelationId.PI_LOCK, CodeMemberRelationId.NORMAL_PRIO, CodeMemberRelationId.PI_BLOCKED_ON, CodeMemberRelationId.REAL_CRED, CodeMemberRelationId.CRED, CodeMemberRelationId.PID, CodeMemberRelationId.TGID,
            CodeMemberRelationId.PRIO, CodeMemberRelationId.SECCOMP, CodeMemberRelationId.COMM,
            CodeMemberRelationId.PI_WAITERS).stream()
            .map(id -> (CodeRule) new BuiltinCodeRule(id)).collect(java.util.stream.Collectors.toList()));
    public static CodeRuleSet builtin() { return BUILTIN; }
    public static MemberOffsetRule memberOffset(String typeName, String member, OffsetPattern pattern) {
        ModelSupport.requireString(member, "member");
        return memberOffset(typeName, List.of(member), pattern);
    }
    public static MemberOffsetRule memberOffset(String typeName, List<String> memberPath, OffsetPattern pattern) {
        return new MemberOffsetRule(new MemberTarget(typeName, memberPath), pattern);
    }
}
