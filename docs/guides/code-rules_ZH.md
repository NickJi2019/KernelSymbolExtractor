# 编写结构化 Code 规则（未发布）

[English](code-rules.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md) · [兼容变化](../release-notes/unreleased_ZH.md)

本页描述当前尚未发布的源码分支，**不适用于 Maven 0.1.0**。Java AST、Kotlin DSL、统一求值器与正式 Java SLEIGH provider 已接通。普通 engine JAR 内含私有 Java runtime、固定 SLA 和唯一 service；Android AAR 经同版本依赖复用该 engine。调用者无需安装 native 库、指定后端路径或选择 ABI。SLA 身份损坏报告 `code.decoder_version_mismatch`，缺失或读取失败报告 `code.decoder_open_failed`；有规则但无 Image 时报告 `code.no_input`，不自动回退。

当前内置规则仅有 `task_struct.prio`、`pid`、`tgid`。验证使用已有机器码向量；平台运行与打包门分别记录在[当前计划](../plan/code-provider-design.md#m4-正式后端装载与平台打包)，不表示任意内核镜像已获支持。Code 输入先支持准备后的 `Arm64Image`；ELF Code 视图尚未接入。现有输入准备仍负责 boot、压缩及来源生命周期。

marker 向量只核对固定 SLEIGH 语言对三个 BTI/PAC/AUT 编码的零效果输出，不证明返回认证或完整架构语义已覆盖。真实镜像的 runtime patch、隐藏控制边和这些机制的语义闭包仍须独立验收；不能由本页的合成向量成功外推。

## Java 调用者

Java 无需 Kotlin builder。工厂生成普通不可变 AST，构造时验证位宽、作用域、变量绑定与预算，不读取输入。

```java
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;

var prio = offset("prio");
var rule = CodeRules.memberOffset("task_struct", "prio", prio,
        returnsAll(scope("task_prio"), argument(0),
                subtract(load32(prio), u32(100))));
var custom = new CodeRuleSet(java.util.List.of(rule));
var configured = KernelExtractors.withCodeRules(custom);
// 或显式选择已有三条普通规则：
var builtins = KernelExtractors.withCodeRules(CodeRules.builtin());
```

`memberOffset` 指定目标字段与要投影的 offset 变量。`returnsAll` 要求所有可行正常返回满足同一变量赋值；这里是从参数 0 指向的对象读取 32 位字段、减去 100 后返回。它不是按函数名选择专用提取算法。函数名与字段语义的对应由规则作者声明。

## Kotlin 编写同一规则树

下列三个规则与 `CodeRules.builtin()` 的 AST 相等。完整示例由 [SleighDslIntegrationTest](../../engine/src/sleighTest/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/sleigh/SleighDslIntegrationTest.kt) 编译并通过公开入口执行。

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

`inFunction` 只产生关系；`memberOffset` 或 `codePredicate` 向规则集添加规则。函数块必须登记恰好一个终端关系，不能依赖 lambda 最后一行隐式返回。表达式和 root 不能跨函数块捕获；函数块、case builder 和外层 builder 离开作用域后均关闭，包括异常路径。最终规则集深度不可变，可供多次阻塞调用使用。

| 编写形式 | 底层 AST／含义 |
|---|---|
| `load32(task + pid)` | `CodeExpression.Load(U32, pid)`，root 单独属于关系 |
| `signExtend64`／`zeroExtend64` | 明确的不同位向量运算，不隐式互换 |
| `returnsAll { case(...) }` | `RulePattern.Returns` 的 root 零／非零返回条件 |
| `allOf(a, b)` | 关系自然连接；相同变量必须相等 |
| `anyOf(a, b)` | 关系并集；未知支路保留不完整状态 |
| `differentOffsets(pid, tgid)` | 绑定后的过滤，不创造变量 |
| `memberOffset(..., pid, relation)` | 同一关系只投影 `pid`，完整 proof 仍保留其他绑定 |

## 普通布尔观察

predicate只描述代码事实；key由调用者命名，不触发专用算法。下面观察指定函数可行路径中是否读取SP_EL0，没有增加builtin规则。

```java
var relation = exists(scope("remove_waiter"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
var rule = CodeRules.codePredicate("remove_waiter.reads_sp_el0", relation);
var query = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
var report = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule))).extract(sources, query);
var result = report.result(query);
if (result.usable()) {
    boolean observed = result.candidates().get(0).value().value();
}
```

Kotlin构造同一AST：

```kotlin
val rules = codeRules {
    val relation = inFunction("remove_waiter") {
        exists(systemRegisterRead(SP_EL0))
    }
    codePredicate("remove_waiter.reads_sp_el0", where = relation)
}
```

`Exists`检查中性指令效果中的实际寄存器读取，不把声明`systemRegister(SP_EL0)`或初始root当作事件。`true`有可行路径witness；`false`需要非空、已闭合检查域及完整absence支持。缺函数、冲突符号、截断、未知指令和预算耗尽不产生false。可证明稳定的有限状态循环可以闭合Exists的检查域；增长状态仍受预算限制。实际callee只按scope显式允许列表展开。

predicate也能包装已有Returns/CallArgument/ValueAt/All/Any关系；同值offset绑定可保留在true witness中，但最终值是`FlagValue`。All连接正tuple，Any合并正tuple；false仅在最终闭域空结果上产生，不能作为tuple加入关系。常量返回可用`returnsAll(argument(0), u32(0))`表达，仍要求至少一次实际可行正常返回才能为true。

predicate witness的`predicateValue()`有值、`byteOffset()`为空。false witness的physicalSites覆盖整个已检查域；候选selection必须选择同一布尔值的全部witness。true/false规则同key但不同结果会保留CONFLICT，不自动选择。其他终态仍检查`result.complete()`、`usable()`和attempt原因；配置predicate不表示某个产品或补丁状态成立。

## 多 caller 交叉验证

调用来源用普通规则表达。例如 Java 的 `callArgument(scope("caller", "task_prio"), argument(0), "sink", 0, expression)` 表示在首次目标调用前验证参数 0；scope 中的 `task_prio` 是明确允许展开的 callee。`valueAt(scope("inline"), argument(1), RulePattern.UseKind.SUBTRACT_RESULT, expression)` 验证局部减法结果，无需要求该前缀之后正常返回。Java 和 Kotlin 的完整多 caller 对照见 [CodeRuleDslTest](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/CodeRuleDslTest.kt)。

将这些来源分别注册为同一字段的规则，再通过既有查询策略要求两份独立 Code 支持：

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

不同 caller 名称、label 或规则数量不产生额外票数。重复使用同一 helper 的字段绑定指令仍是一组；实际独立的 inline 绑定站点才可能形成另一组。无法证明物理分离时保守合组。不同 offset 保留为 `CONFLICT`，不按多数选择。不同输入是否同核仍由 caller 保证。

## 查看证据和管理资源

先检查 `result.usable()`。有候选且 `complete=false` 表示有效局部 witness 尚未关闭整个搜索域；不能直接作为可用结果。native／合同失败清除本次关系候选并保留 FAILED。无适用规则、无输入、未知指令、缺后端与符号冲突各自保留终态及原因。

对每份 `CandidateEvidence`，沿 `codeRule()` 查看完整 `CodeRuleObservation.semanticProof()`，再用 `codeSelection().witnessIndexes()` 选择该候选同值的**全部** witnesses。每个 witness 的 `offsetBindingSites()` 是逐变量物理支持；`instructions()` 与 `mapping()` 解释站点坐标。完整性和 symbol dependencies 随 attempt 保留；纯 merge 不重新执行机器码，也不裁剪 selection 或把未闭合覆盖提升为完整。

这些引用是 Optional。确认该份 evidence 属于 Code 后可这样解包：

```java
var observation = evidence.codeRule().orElseThrow();
var proof = observation.semanticProof().orElseThrow();
var indexes = evidence.codeSelection().orElseThrow().witnessIndexes();
```

`configured.extract(...)` 管理准备和关闭；`configured.analyzer().analyzePrepared(request, resources)` 沿既有 `ExtractionOutcome` 返回终态，仅借用 caller 已准备的资源。decoder 在借用结束前关闭，prepared owner 仍由 caller 关闭。默认 `KernelExtractors.extract` 与无参 `KernelAnalyzer` 使用空规则集，不隐式启用 Code。

## 在本分支验证

```sh
./gradlew :engine:test --tests '*Code*Test' :engine:sleighTest :engine:packagedSleighTest
```

维护者构建需要 JDK 21 运行 Gradle、JDK 25 将上游源码编译为 Java 17、JDK 17 验证，以及 CMake/Ninja/C++ 生成固定 SLA、Android build-tools 37.0.0 提供 R8。`:engine:prepareSleighSource` 显式准备固定干净的 Ghidra checkout；也可用 `-Pkse.ghidraSource=/absolute/path/to/ghidra` 指定已有源码。固定官方发行包会下载并校验，仅用于构建期编译参照。身份来源见 [backend.properties](../../engine/src/main/sleigh/backend.properties)，裁剪与包名隔离见 [sleigh-java.gradle.kts](../../engine/sleigh-java.gradle.kts)。调用者只需 Java 17+ 或 Android API 31+。显式 `javaSleighDifferentialTest` 还会在 macOS arm64 构建仅用于测试的 JNI 对照。

decoder 从有界包内资源流读取 SLA 并核对固定摘要。每次 open 独占 Java runtime、每窗口 context 与有界身份账本；close 在资源 borrow 结束前释放引用。正式路径不提取 native 库、不创建临时文件，也不调用 `System.load`。Ghidra 与 Guava runtime 类迁入 KSE 私有包，不成为调用者的传递依赖。

Android 要求 API 31+；配置 SDK 37 和 `ANDROID_HOME` 后执行 `:android:assembleRelease`。AAR 携带consumer keep规则并依赖同版本Java engine；正式运行路径不使用NDK、ABI filter或`System.loadLibrary`。默认空规则入口仍不启用 Code。

使用 `verifyReleaseJavaConsumer verifyReleaseAndroidConsumer` 运行空缓存、固定 Maven 坐标的本地独立 consumer，按摘要核对当前 JAR/AAR，不上传。运行真实压缩 APK 时使用 `verifyReleaseAndroidConsumerDevices`，任务在构建目录创建独立AVD，使用已安装的API31/google_apis及API35/google_apis_ps16k arm64镜像，只拥有自己启动的只读模拟器。service keep 由 library 提供；样例仅保留自身 smoke 入口与共享测试框架所需 Kotlin 名称。结果与限制见[唯一计划 J2](../plan/MASTER-PLAN.md)。

以上门验证合成向量、装载和资源生命周期，不替代真实内核或实体设备验证。
