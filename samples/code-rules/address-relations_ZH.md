# 地址、条件与事件样例

[English](address-relations.md) · **简体中文**

[样例目录](README.md) · [规则指南](../../docs/guides/code-rules_ZH.md) · [合同参考](../../docs/reference/code-rules_ZH.md)

以下使用本分支未发布的节点，不能假定 Maven 1.0.0 已包含。[完整 Java 源码](java/example/AddressTaskRules.java)参与现有 SLEIGH 测试编译。函数名与语义对应由调用者提供。这些 Android 5.10 ARM64 写法不构成广泛支持或设备验证声明。builtin 仍为空。

## Kotlin：地址和同事件关联

导入 `api.code.*`、`api.code.dsl.*` 和 `CodeRoot.SystemRegister.SP_EL0`：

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

`addressOf` 只求地址，`read32`／`read64` 才读取。`callArguments` 的全部参数属于同一次调用，`store` 关联同一次写入的地址和值，`compareAt` 不断言比较结果为真。成员偏移均为变量。

## Java：同一 AST

导入 `api.code.*` 并静态导入 `CodePatterns.*`：

```java
var offset = CodePatterns.offset("normal_prio");
var priority = read32(addressOf(CodeRoot.SystemRegister.SP_EL0, offset));
var relation = store(scope("queue_me"), rootValue(argument(0)),
    select(compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)),
        priority, u32(100)));
var rule = CodeRules.memberOffset("task_struct", "normal_prio", offset, relation);
```

## 捕获真实值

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

条件仅限制已捕获的值，不再读一次同址内存。子规则沿原状态继续，空域不证明不存在。Java 对照和规则构造限制见[捕获指南](../../docs/guides/code-rules_ZH.md#捕获实际值后继续)。

## 原子尝试

Java沿用静态导入：

```java
var lock = offset("lock");
var attempt = atomicAccess(scope("lock_attempt"),
        RulePattern.AtomicKind.COMPARE_EXCHANGE,
        addressOf(argument(0), lock), u32(0), u32(1));
```

该规则观察首次 CAS 尝试的地址及 expected/update，不证明修改成功或锁已获取。需要结果时用 `captureAtomicResult`，需要首事件分派时用 `onFirstAtomic`。返回宽度、独占监视器及后续读取的限制见[原子合同](../../docs/reference/code-rules_ZH.md#atomic)。

在 [Java 样例](java/example/AddressTaskRules.java)中，`create()`、`capturedValueRules()` 和 `atomicAttempt()` 分别对应[三份 CLI 请求](../../docs/guides/cli_ZH.md)。`prioritySources()` 展示如何为同一字段注册多个来源。
