# 编写结构化 Code 规则

[English](code-rules.md) · **简体中文**

[文档首页](../README_ZH.md) · [使用 Code](code-provider_ZH.md) · [规则合同](../reference/code-rules_ZH.md) · [API 入口](../reference/api_ZH.md)

本页面向编写规则的 Java/Kotlin 调用者。已有规则的加载和报告读取见 [Code provider 指南](code-provider_ZH.md)。**捕获、显式地址、原子和内存域扩展尚未发布**；使用这些节点需要本分支源码，不能假定 Maven 1.0.0 已包含。兼容变化见[未发布说明](../release-notes/unreleased_ZH.md)。

Java 工厂与 Kotlin DSL 生成同一个不可变 AST。构造规则只验证模型，不读取镜像；字段名称不选择专用算法。`CodeRules.builtin()` 当前为空，规则由调用者提供。

## 从 Java 规则开始

静态工厂直接返回公共 Java 节点，不需要 Kotlin receiver。下面片段使用已发布的基础写法：

```java
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;

var prio = offset("prio");
var rule = CodeRules.memberOffset("task_struct", "prio", prio,
        returnsAll(scope("task_prio"), argument(0),
                subtract(load32(prio), u32(100))));
var configured = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule)));
// After adding samples/code-rules/java/example/TaskRules.java to your application:
var sampled = KernelExtractors.withCodeRules(example.TaskRules.create());
```

`returnsAll` 要求每个可行正常返回都满足同一绑定：从参数 0 指向的对象读取 32 位字段，减去 100 后返回。偏移由分析求得，不写死在规则中。

## 用 Kotlin 编写 PRIO、PID/TGID

```kotlin
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRoot.SystemRegister.SP_EL0

val rules = codeRules {
    val prio = offset("prio")
    val priority = inFunction("task_prio") {
        val task = argument(0)
        returnsAll(load32(task + prio) - u32(100))
    }
    memberOffset("task_struct", "prio", prio, priority)

    val pid = offset("pid")
    val tgid = offset("tgid")
    val packed = inFunction("bpf_get_current_pid_tgid") {
        val task = systemRegister(SP_EL0)
        val value = signExtend64(load32(task + pid)) or
            (zeroExtend64(load32(task + tgid)) shl 32)
        returnsAll {
            case(task.isZero(), bits64(-22))
            case(task.isNonZero(), value)
        }
    }
    val relation = allOf(packed, differentOffsets(pid, tgid))
    memberOffset("task_struct", "pid", pid, relation)
    memberOffset("task_struct", "tgid", tgid, relation)
}
val configured = KernelExtractors.withCodeRules(rules)
```

这与[完整 Java 样例](../../samples/code-rules/java/example/TaskRules.java)表达同一组规则。样例仅针对 Android 5.10 ARM64，未经广泛验证，不是跨内核支持承诺。

`inFunction` 产生关系；`memberOffset` 或 `codePredicate` 将关系注册为规则。函数块必须登记一个终端关系，不能依赖 lambda 最后一行。不同函数块的 root 和表达式不能互用。PID/TGID 共用一个关系，但分别投影两个变量；`differentOffsets` 只过滤已有绑定。

## 选择关系，而不是拼路径

| 需求 | 写法 |
|---|---|
| 全部正常返回符合关系 | `returnsAll` |
| 在局部指令结果处取证 | `valueAt` |
| 同一调用的多个参数 | `callArguments` |
| 同一次写入的地址和值 | `store` |
| 观察比较指令，不断言结果为真 | `compareAt` |
| 保留一个值并沿原状态继续 | `captureValue` |
| 连接已有绑定 / 合并来源 | `allOf` / `anyOf` |

`allOf` 是变量自然连接，不是“先执行 A 再执行 B”；有先后关系时用捕获。完整语义见[关系与作用域](../reference/code-rules_ZH.md#relations)。

## 捕获实际值后继续

以下 Java 片段沿用上面的静态导入，并导入 `api.ScalarWidth`：

```java
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;

var d = offset("real_cred");
var credential = capture("credential", ScalarWidth.U64);
var s = scope("get_task_cred");
var relation = captureValue(s, credential, RulePattern.UseKind.LOAD_RESULT,
    read64(addressOf(argument(0), d)),
    compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(credential), bits64(0)),
    valueAt(s, argument(0), RulePattern.UseKind.LOAD_RESULT,
        read32(capturedValue(credential))));
```


condition 限定已捕获值的域，child 沿同一状态继续，不是重跑函数或重新读取同址内存。空域和未知域不能证明不存在；条件外行为不计为通过。[地址与事件样例](../../samples/code-rules/address-relations_ZH.md)提供 Kotlin 对照及原子示例。

## 用独立调用来源交叉验证

分别注册同一目标的规则：例如 `callArgument` 观察调用参数，`valueAt` 观察内联局部运算，然后用查询策略要求独立证据：

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

此片段假定 `configured` 已配置多条来源规则，`sources` 由调用者提供。策略不会自动创建来源。不同名称、label、规则数量不增加票数；共用 helper 的同一绑定指令仍是一组，独立内联站点才可能增加支持。已知不同值保留冲突。调用者保证输入属于同一内核。

## 使用结果及 CLI

先检查 `result.usable()`，再取候选。局部支持充分时可出现 `usable=true`、`complete=false`；这不是全路径证明，也不要求启用自动选值。布尔 false、显式返回关系和未知结果的区别见[规则证据合同](../reference/code-rules_ZH.md#evidence)。

CLI序列化的是 AST，不是 Kotlin lambda。[节点标签与字段](../reference/code-rules_ZH.md#wire)和[完整基础请求](../../samples/code-rules/requests/task-offsets.json)可供手写请求参考；运行方法见[CLI指南](cli_ZH.md)。

需要声明私有内存、分离区间或原子结果时，先阅读[条件域边界](../reference/code-rules_ZH.md#memory)。这些都是调用者前提，不是分析器自动推导的事实。
