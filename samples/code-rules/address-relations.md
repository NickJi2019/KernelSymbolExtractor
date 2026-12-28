# Address, condition and event examples

**English** · [简体中文](address-relations_ZH.md)

[Sample index](README.md) · [Rule guide](../../docs/guides/code-rules.md) · [Contract reference](../../docs/reference/code-rules.md)

These examples use unreleased nodes in this branch, not necessarily Maven 1.0.0. The [complete Java source](java/example/AddressTaskRules.java) is compiled by the existing SLEIGH test source set. Callers supply the function-to-meaning association. These Android 5.10 ARM64 forms do not establish broad kernel or device support. Builtin remains empty.

## Kotlin: addresses and same-event relations

Import `api.code.*`, `api.code.dsl.*` and `CodeRoot.SystemRegister.SP_EL0`:

```kotlin
val rules = codeRules {
    val comm = offset("comm")
    val normal = offset("normal_prio")
    val tasks = offset("tasks")

    memberOffset("task_struct", "comm", comm, inFunction("bpf_get_current_comm") {
        val current = systemRegister(SP_EL0)
        underGuard(current, RulePattern.Guard.ROOT_NONZERO)
        callArguments("strncpy",
            0 to rootValue(argument(0)),
            1 to addressOf(current + comm),
            2 to (rootValue(argument(1)) and bits64(0xffffffffL)))
    })

    memberOffset("task_struct", "normal_prio", normal, inFunction("queue_me") {
        val priority = read32(systemRegister(SP_EL0) + normal)
        store(rootValue(argument(0)), select(
            compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)),
            priority, u32(100)))
    })

    memberOffset("task_struct", "tasks", tasks, inFunction("show_state_filter") {
        val initial = globalAddress("init_task")
        compareAt(compare(CodeCondition.Operator.EQUAL,
            read64(initial + tasks) - tasks, rootValue(initial)))
    })
}
```

`addressOf` computes an address; `read32`/`read64` read it. All `callArguments` inputs belong to one call, `store` pairs one store’s address and value, and `compareAt` does not assert that the comparison is true. Member offsets remain variables.

## Java: the same AST

Import `api.code.*` and statically import `CodePatterns.*`:

```java
var offset = CodePatterns.offset("normal_prio");
var priority = read32(addressOf(CodeRoot.SystemRegister.SP_EL0, offset));
var relation = store(scope("queue_me"), rootValue(argument(0)),
    select(compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)),
        priority, u32(100)));
var rule = CodeRules.memberOffset("task_struct", "normal_prio", offset, relation);
```

## Capture an actual value

```kotlin
val rules = codeRules {
    val realCred = offset("real_cred")
    memberOffset("task_struct", "real_cred", realCred, inFunction("get_task_cred") {
        captureValue("credential", RulePattern.UseKind.LOAD_RESULT,
            read64(argument(0) + realCred)) { credential ->
            underCondition(compare(CodeCondition.Operator.NOT_EQUAL, credential, bits64(0)))
            valueAt(RulePattern.UseKind.LOAD_RESULT, read32(credential))
        }
    })
}
```

The condition restricts the captured value without rereading the address. The child continues in the same state; an empty domain does not prove absence. See the [capture guide](../../docs/guides/code-rules.md#capture-an-actual-value-and-continue) for Java and construction constraints.

## Atomic attempts

Using the same Java static imports:

```java
var lock = offset("lock");
var attempt = atomicAccess(scope("lock_attempt"),
        RulePattern.AtomicKind.COMPARE_EXCHANGE,
        addressOf(argument(0), lock), u32(0), u32(1));
```

This observes the address and expected/update operands of the first CAS attempt; it does not prove successful modification or lock acquisition. Use `captureAtomicResult` for the result and `onFirstAtomic` for dispatch. Result widths, monitor state and fresh-read boundaries are defined in the [atomic contract](../../docs/reference/code-rules.md#atomic).

The full Java source also contains conditional captures, array-address and atomic entry examples. Check the actual symbols and source relationships before using them, then inspect usability, coverage and dependencies. Sample symbol names are not stable interfaces across all kernels.
