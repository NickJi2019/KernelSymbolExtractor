# 编写结构化 Code 规则

[English](code-rules.md) · **简体中文**

[文档首页](../README_ZH.md) · [使用 Code](code-provider_ZH.md) · [规则合同](../reference/code-rules_ZH.md) · [API 入口](../reference/api_ZH.md)

本页面向编写规则的 Java/Kotlin 调用者。已有规则的加载和报告读取见 [Code provider 指南](code-provider_ZH.md)。**捕获、显式地址、原子和内存域扩展尚未发布**。使用这些节点需要本分支源码，不能假定 Maven 1.0.0 已包含。兼容变化见[未发布说明](../release-notes/unreleased_ZH.md)。

Java 工厂与 Kotlin DSL 生成同一个不可变 AST。构造规则只验证模型，不读取镜像。字段名称不选择专用算法。`CodeRules.builtin()` 当前为空，规则由调用者提供。

初次使用可先[运行合成镜像示例](../tutorials/first-code-rule_ZH.md)，再用下面的 Java 或 Kotlin 写法构造同一关系。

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

`inFunction` 产生关系。`memberOffset` 或 `codePredicate` 将关系注册为规则。函数块必须登记一个终端关系，不能依赖 lambda 最后一行。不同函数块的根对象和表达式不能互用。PID/TGID 共用一个关系，但分别投影两个变量。`differentOffsets` 只过滤已有绑定。

<a id="derive"></a>
## 从源码选择约束

以 `return p->prio - 100;` 为例。先确定未知量是成员相对 `p` 的字节偏移。再核对目标构建中字段的宽度、常量展开值以及函数参数。这里假定 `p` 来自参数 0，读取宽度为 32 位，减数为 100。

选择一条能区分附近字段的关系。下面每行都是 Kotlin `inFunction` 块中的一种写法，`task` 和 `prio` 沿用上例。

| 观察到的行为 | 关系 | 还可能匹配什么 |
|---|---|---|
| 函数直接返回计算结果 | `returnsAll(load32(task + prio) - u32(100))` | 具有同样返回公式的其他字段 |
| 函数内联后，减法还在，结果用于后续运算 | `valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))` | 同一函数中其他减 100 的字段 |
| 只能确认一次读取 | `valueAt(LOAD_RESULT, load32(task + prio))` | 同一对象上的其他 32 位字段 |

后两行的枚举来自 `RulePattern.UseKind`。内联后要在调用者中重新确认对象来自哪个参数。若减法也消失了，寻找仍能区分目标的调用参数或其他使用位置。仅凭读取宽度就命名字段可能[把 72 当成 48](../tutorials/first-code-rule_ZH.md#local)。

检查规则时，先加入一次无关读取，再改变目标字段的位移。好的规则应忽略前者并跟随后者变化。若多个字段仍符合关系，增加[独立来源](#callers)，并检查各自绑定的位置。重复注册同一条读取无法消除歧义。

## 按观察位置选择关系

| 需求 | 写法 |
|---|---|
| 全部正常返回符合关系 | `returnsAll` |
| 在局部指令结果处取证 | `valueAt` |
| 同一调用的多个参数 | `callArguments` |
| 同一次写入的地址和值 | `store` |
| 观察比较指令，不断言结果为真 | `compareAt` |
| 保留一个值并沿原状态继续 | `captureValue` |
| 连接已有绑定 / 合并来源 | `allOf` / `anyOf` |

`allOf` 是变量自然连接，不是“先执行 A 再执行 B”。有先后关系时用捕获。完整语义见[关系与作用域](../reference/code-rules_ZH.md#relations)。

## 捕获实际值后继续

以下 Java 片段沿用上面的静态导入，并导入 `io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth`：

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


子规则沿原状态继续执行，只检查已捕获指针非空的路径。再次读取同一地址可能得到不同的值。空域和未知域不能证明不存在。条件外行为不计为通过。[地址与事件样例](../../samples/code-rules/address-relations_ZH.md)提供 Kotlin 对照及原子示例。

## 观察布尔事件

查询一次实际的 `SP_EL0` 读取。Java 沿用上面的导入，另导入 `io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery`。`sources` 是调用者提供的镜像和符号表。

```java
var query = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
var event = exists(scope("remove_waiter"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
var rule = CodeRules.codePredicate(query.key(), event);
var extractor = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule)));
var result = extractor.extract(sources, query).result(query);
if (result.usable()) {
    System.out.println(result.candidates().get(0).value().value());
}
```

```kotlin
val rules = codeRules {
    val event = inFunction("remove_waiter") { exists(systemRegisterRead(SP_EL0)) }
    codePredicate("remove_waiter.reads_sp_el0", where = event)
}
```

`true` 表示在可行路径观察到读取。`false` 要求完整检查非空范围且没有匹配。缺符号或仅搜索部分路径时，不能据此返回 `false`。

<a id="callers"></a>
## 用独立调用来源交叉验证

Java 和 Kotlin 示例都接收同一内核的 Image 和 System.map 组成的 `List<KernelSource>`。`ProviderSelection` 限定只运行 Code，和下面的 CLI 请求一致。`AllowIndependentRecipes` 要求两组独立的 Code 证据。只设置验证策略时，其他适用的提供者仍可参与查询。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

class PriorityExample {
    static void printPriorityOffset(List<KernelSource> sources) {
        var extractor = KernelExtractors.withCodeRules(example.AddressTaskRules.prioritySources());
        var query = new FactQuery.MemberOffset(
                FactScope.kernelImage(), "task_struct", List.of("prio"),
                new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2),
                ProviderSelection.of(ProviderKind.ARM64_DISASSEMBLY));
        var result = extractor.extract(sources, query).result(query);
        if (result.usable()) {
            System.out.println(result.candidates().get(0).value().value());
        } else {
            System.out.println("No usable offset, state=" + result.state());
        }
    }
}
```

将 [AddressTaskRules.java](../../samples/code-rules/java/example/AddressTaskRules.java) 加入应用源码。`prioritySources()` 注册三条规则。`task_prio` 检查返回值，`caller` 检查交给 `sink` 的参数 0，`inline` 检查参数 1 所指对象参与的减法。函数名是示例占位符，请按输入符号调整。

```kotlin
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.UseKind.SUBTRACT_RESULT

fun printPriorityOffset(sources: List<KernelSource>) {
    val rules = codeRules {
        val prio = offset("prio")
        val helper =
            inFunction("task_prio") {
                val task = argument(0)
                returnsAll(load32(task + prio) - u32(100))
            }
        val caller =
            inFunction("caller", callees = listOf("task_prio")) {
                val task = argument(0)
                callArgument("sink", 0, load32(task + prio) - u32(100))
            }
        val inline =
            inFunction("inline") {
                val task = argument(1)
                valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))
            }
        memberOffset("task_struct", "prio", prio, helper)
        memberOffset("task_struct", "prio", prio, caller)
        memberOffset("task_struct", "prio", prio, inline)
    }
    val query = FactQuery.MemberOffset(
        FactScope.kernelImage(), "task_struct", listOf("prio"),
        VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2),
        ProviderSelection.of(ProviderKind.ARM64_DISASSEMBLY)
    )
    val result = KernelExtractors.withCodeRules(rules).extract(sources, query).result(query)
    if (result.usable()) {
        println(result.candidates().single().value().value())
    } else {
        println("No usable offset, state=" + result.state())
    }
}
```

### 从报告区分缺失、重复和冲突

在仓库根目录构建 `./gradlew :cli:installDist`，再运行 `python3 samples/code-rules/compare-prio.py`。[样例](../../samples/code-rules/compare-prio.py)的最后四个场景使用上述三种关系，查询限定为 Code，要求两组独立支持，使用默认选值行为。数字为字节偏移，— 表示合成符号表没有该函数。

| 样例 | task_prio | caller | inline | 报告与处理 |
|---|---|---|---|---|
| `missing` | 48 | — | 48 | 两处独立读取支持 48，输出可用。缺失来源没有投反对票 |
| `agree` | 48 | 48 | 48 | 三个函数各自读取字段，输出 48 |
| `conflict` | 48 | 48 | 52 | 48 满足策略，52 仍是冲突候选。`state=conflict`，默认不选值 |
| `relay` | 48 | 48 | — | `caller` 把 `task_prio` 的返回值传给 `sink`，共用一次读取。`state=value`，但 48 的 `policySatisfied=false` |

每个候选单独列出策略判定和支持它的读取位置。例如，`relay` 中的 `caller@256` 和 `task_prio@256` 指向镜像中同一个字节位置。规则名不同，仍只算一组。`split` 展示了相反的情况，同一条规则可以支持两个不同候选。

```text
split         1  conflict      yes       no           -
  candidate 48  policy unmet  task_prio@260
  candidate 52  policy unmet  task_prio@268
```

- **追溯候选**。从 `rawResult.candidates` 逐个读取 `evidence`。对每条 Code 证据，用 `codeSelection.witnessIndexes` 选出该证据的 `codeRule.semanticProof.witnesses` 中对应的见证。样例每条规则只绑定一个偏移，读取位置取自见证的 `offsetBindingSites`。单个 `semanticProof.byteOffset` 无法表示上述两个候选。
- **排查缺值**。从 `rawResult.attempts` 查找未贡献候选的观测和尝试原因。本例中缺少符号会显示 `code.no_match`。实际排查还要检查符号查询依赖，仅凭该原因无法断定函数被内联。

**两个独立位置也可能读错同一个字段。** `weak` 的两条分支都先读取无关字段 72，策略通过但选错了值。`specific` 保留减 100 的约束后，两处都匹配到 48。交叉验证时，尽量组合有不同辨识条件的关系。

## 使用结果及 CLI

先检查 `result.usable()`，再取候选。局部支持充分时可出现 `usable=true`、`complete=false`。这不是全路径证明，也不要求启用自动选值。布尔 false、显式返回关系和未知结果的区别见[规则证据合同](../reference/code-rules_ZH.md#evidence)。

CLI 序列化的是 AST，不是 Kotlin lambda。[节点标签与字段](../reference/code-rules_ZH.md#wire)和[完整基础请求](../../samples/code-rules/requests/task-offsets.json)可供手写请求参考。运行方法见[CLI指南](cli_ZH.md)。
私有内存和区间分离由调用者[声明为前提](../reference/code-rules_ZH.md#memory)。要取得原子操作的旧值或状态，用 [`CaptureAtomicResult`](../reference/code-rules_ZH.md#atomic) 捕获事件结果。独占监视器关系未知时，约束状态为 0 也不能确认写入成功。
