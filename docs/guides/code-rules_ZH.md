# 编写结构化 Code 规则

语义工作额度默认关闭。性能诊断时，在provider初始化前通过JVM参数`-Dkse.debug.semanticLimits=true`启用原有指令／状态／表达式及局部求解、绑定、工作内存槽和深度阈值；不增加AST/DSL或Java API参数。取消响应和未支持语义报告仍然有效。缓存保留容量及保守证明的前瞻范围不会让生产执行因额度终止。下文预算耗尽的说明适用于显式debug模式，输入校验不变。

无溢出的正常量乘积可参与条件比较：先证明原标量全取值域乘系数不会超出结果位宽，再保留读取身份与整数缩放关系。常量区间逆映射使用精确上取整；双变量无符号关系使用有界单调传播。可能溢出、双变量乘法及未支持的有符号缩放关系仍未知；超过既有条件预算也不判为无解。公共 AST/DSL/API 不变。 反向且系数成比例的无符号约束会先作精确矛盾检查，避免不可行子分支靠反复提高下界耗尽预算；未发现矛盾仍须完成既有可行性检查。同址fresh读取不会因此合并。

连续位片段可与其它标量参与比较，但求解器只在当前分支对原读取的全部约束都局限于同一片段时消去未观察位。一元位域条件同步重映射，片段范围保持为[0,2^bits)；有符号比较按结果位宽解释。完整值关联、重叠的不同片段及跨界条件仍保留未知，同址新读取保持独立。该能力属于内部执行语义，不新增公共AST节点。

[English](code-rules.md) · **简体中文**

未发布的通用扩展已加入显式地址、嵌套读取、条件选择、比较事件及同一次写入／调用的多值关联。Java/Kotlin完整写法和条件域含义见[地址与事件样例](../../samples/code-rules/address-relations.md)；下面的旧Load与返回规则写法继续有效。`AtomicAccess`只观察首个原子写尝试的输入，`EXCLUSIVE_LOAD_RESULT`保留独占读身份；均不代表写成功或已持锁。

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md) · [兼容变化](../release-notes/1.0.0_ZH.md)

只想使用已有规则或排查结果？先看[使用 Code provider 并读懂报告](code-provider_ZH.md)。

Java 工厂和 Kotlin DSL 生成相同的不可变规则。规则由调用者提供，`CodeRules.builtin()` 保留但当前返回空规则集；[samples/code-rules](../../samples/code-rules/README.md) 提供 Java 和 CLI 示例。

| 示例规则目标 | 含义 |
|---|---|
| `task_struct.prio` | 任务优先级 |
| `task_struct.pid` | 任务 ID |
| `task_struct.tgid` | 线程组 ID |

样例展示以上三个成员。这些规则仅针对 Android 5.10 ARM64，尚未经广泛验证，暂不纳入 builtin。实际结果取决于镜像和符号信息。布尔查询需要自行定义规则。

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
// 将 samples/code-rules/java/example/TaskRules.java 加入应用源码后：
var sampled = KernelExtractors.withCodeRules(example.TaskRules.create());
```

`memberOffset` 指定目标字段与要投影的 offset 变量。`returnsAll` 要求所有可行正常返回满足同一变量赋值；这里是从参数 0 指向的对象读取 32 位字段、减去 100 后返回。它不是按函数名选择专用提取算法。函数名与字段语义的对应由规则作者声明。

## Kotlin 编写同一规则树

下列三个规则与 `samples/code-rules` 的 Java 示例 AST 相等。完整示例由 [SleighDslIntegrationTest](../../engine/src/sleighTest/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/decoder/sleigh/SleighDslIntegrationTest.kt) 编译并通过公开入口执行。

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

predicate只描述代码事实；key由调用者命名，不触发专用算法。下面观察指定函数可行路径中是否读取SP_EL0，规则由调用者显式提供。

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

`Exists`检查中性指令效果中的实际寄存器读取，不把声明`systemRegister(SP_EL0)`或初始root当作事件。`true`有可行路径witness；`false`需要非空、已闭合检查域及完整absence支持。缺函数、冲突符号、输入截断、未知指令和预算耗尽不产生false。可证明稳定的有限状态循环可以闭合Exists的检查域；增长状态仍受预算限制。实际callee只按scope显式允许列表展开。

事件关系可用`StateInvariant`义务记录循环覆盖：同一程序点的活值、读取别名、栈、调用帧、独占监视器、本地事件状态和全部相关路径条件必须等价。只有与活状态、查询根和未支持条件完全不连通、且已由到达路径检查覆盖的旧约束分量才能省去；间接关联条件及已被覆盖参数的返回case条件仍须保留。完整覆盖事件域不表示循环终止；仅省预算的去重键、增长地址或丢弃条件不足以提供该证明。成员`Returns`维持原返回覆盖要求。`EvaluationStop`单列预算或失败停止，即使顶层reason已记录较早的unknown，调用者仍应检查完整义务列表。

同次调用的代码规则共享固定资源预算。执行器在同一线程分步轮转规则／镜像，并在关系合并时让出执行机会；报告仍按请求／规则／镜像顺序输出。短来源可以在复杂来源停止前完成，但有限预算不保证所有来源完成，也不保证改变请求排列后未完成候选完全相同。单项请求的成功不能代替组合请求的覆盖结果。

实际展开的callee在返回时保留逐指令计算出的寄存器、标志和路径关联，不再额外套用ABI clobber，也不恢复调用前的volatile值。未知callee和未证明的返回地址内存仍保持未知。条件可以联合完整值比较与截断、零扩展、位移、连续掩码产生的位片段；片段始终关联原捕获值，不当作独立布尔量。未支持的稀疏掩码或有界传播超限仍是未知。

间接调用保留实际目标值；当前可证明为映射内对齐常量的目标复用既有调用参数匹配与callee准入。目标未知或不可用时报告`code.call_target_unproven`，不会按符号名称猜测回调，也不假定它返回。显式允许callee仍不替代返回地址与资源证明。

predicate也能包装已有Returns/CallArgument/ValueAt/All/Any关系；同值offset绑定可保留在true witness中，但最终值是`FlagValue`。All连接正tuple，Any合并正tuple；false仅在最终闭域空结果上产生，不能作为tuple加入关系。常量返回可用`returnsAll(argument(0), u32(0))`表达，仍要求至少一次实际可行正常返回才能为true。

predicate witness的`predicateValue()`有值、`byteOffset()`为空。false witness的physicalSites覆盖整个已检查域；每份候选selection选择同一布尔值的一组非空witness，完整observation保留全部见证。true/false规则同key但不同结果会保留CONFLICT，不自动选择。其他终态仍检查`result.complete()`、`usable()`和attempt原因；配置predicate不表示某个产品或补丁状态成立。

## 捕获真实值并继续

`CodeCapture` 定义词法值身份，`CapturedValue` 引用它，`CaptureValue` 在首个实际匹配事件中求offset并保存值，通过condition限定域后，执行本指令剩余效果，再沿同一状态进入child。[Java/Kotlin示例](../../samples/code-rules/address-relations.md#实际值捕获与条件域)使用同一AST，不重跑函数、不假定callee返回。

condition只能用已绑定capture、入口根、常数和已求offset，不能新增内存读取。完整CodeRule拒绝自由引用、重名、宽度不一致及跨scope；child限同scope叶关系或嵌套capture/guard，不接受独立All/Any。后续同址读取仍fresh，不因捕获而假定内存未变。

ConditionDomain记录可行的条件域，ConditionDomainExcluded记录域外；空域或未知域不能证明absence。未知前缀、陷阱、等待及共享预算仍生效。Sony的条件usage来源只证明读出凭据指针非空的域，原无条件来源仍未闭合。

`CaptureAtomicResult(capture, access, condition, child)`复用AtomicAccess的kind、地址和输入匹配，捕获该次原子操作的实际模型结果。STXR的结果始终为U32状态，即使写入64位；CAS/SET/CLEAR则返回访问宽度的旧值。kind或输入不匹配就结束该前缀，不跳过它找后续操作。未知monitor不能靠声明status=0修复；两个状态分支默认保留，只有显式条件才限定域。后续同址读取仍fresh，原AtomicAccess仍只表示尝试。

## 多 caller 交叉验证

调用来源用普通规则表达。例如 Java 的 `callArgument(scope("caller", "task_prio"), argument(0), "sink", 0, expression)` 表示在首次目标调用前验证参数 0；scope 中的 `task_prio` 是明确允许展开的 callee。`valueAt(scope("inline"), argument(1), RulePattern.UseKind.SUBTRACT_RESULT, expression)` 验证局部减法结果，无需要求该前缀之后正常返回。Java 和 Kotlin 的完整多 caller 对照见 [CodeRuleDslTest](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/api/code/dsl/CodeRuleDslTest.kt)。

将这些来源分别注册为同一字段的规则，再通过既有查询策略要求两份独立 Code 支持：

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

不同 caller 名称、label 或规则数量不产生额外票数。重复使用同一 helper 的字段绑定指令仍是一组；实际独立的 inline 绑定站点才可能形成另一组。无法证明物理分离时保守合组。原始报告中的不同 offset 保留为 `CONFLICT`；显式输出选择见[输出指南](cli_ZH.md#默认关闭的自动选值)，不改变原报告。不同输入是否同核仍由 caller 保证。

## 查看证据和管理资源

先检查 `result.usable()`。合格局部Code见证满足请求的验证策略、依赖可用且没有已知冲突时，即使 `complete=false` 也可正常使用；覆盖不完整不会被改写成完整。`output(query)` 默认即可返回这种推测，无需打开自动选值。局部 `ValueAt(LOAD_RESULT)` 按位宽和读取依赖定位线索，已有解释器检查实际根对象、条件、内存和允许的调用；满足策略后停止额外路径并释放状态。其它声明来源仍保留各自尝试。静态形状不直接投票；未知/未搜索来源不证明不存在，显式 `Returns`、负predicate和All的完整绑定仍遵守原语义。后端／合同失败清除本次关系候选并保留 FAILED。无适用规则、无输入、未知指令、缺后端与符号冲突各自保留终态及原因。

局部标量分析可保留已识别但数值未建模的系统寄存器效果。当前仅对确切的ICC_PMR_EL1读写作这种投影：读值始终未知，写后不推断读回相等；不相关的访问可继续，依赖未知值且无法消除影响的地址、分支或匹配仍保留未证明。该路径以合法局部指令执行为域，不证明访问权限、异常恢复、物理／虚拟路由、中断屏蔽或等待进展；其它系统控制寄存器不会自动获得同样处理。

未知条件可在受限的前向直线区间汇合：两侧相同的寄存器值保留，不同值变为UNKNOWN，不能任选一侧或凭空构造可筛选的符号。区间最多32条，只接受寄存器复制／扩展与已支持的不透明系统标量访问；内存访问、调用、陷阱、嵌套控制流、SP写入或可观察事件都会阻止这种汇合。只有后续关系不依赖被丢弃的差异才可能闭合；报告站点集合包含证明所检查的两侧，不是一次动态执行轨迹。

对每份 `CandidateEvidence`，沿 `codeRule()` 查看完整 `CodeRuleObservation.semanticProof()`，再用 `codeSelection().witnessIndexes()` 选择该份evidence所支持的一组同值witness；独立组可拆为多份evidence，observation仍保留全部见证。重复执行或共用物理绑定位置不能增加独立票数。每个 witness 的 `offsetBindingSites()` 是逐变量物理支持；`instructions()` 与 `mapping()` 解释站点坐标。完整性和 symbol dependencies 随 attempt 保留；纯 merge 不重新执行机器码，也不裁剪 selection 或把未闭合覆盖提升为完整。

这些引用是 Optional。确认该份 evidence 属于 Code 后可这样解包：

```java
var observation = evidence.codeRule().orElseThrow();
var proof = observation.semanticProof().orElseThrow();
var indexes = evidence.codeSelection().orElseThrow().witnessIndexes();
```

`configured.extract(...)` 管理准备和关闭；`configured.analyzer().analyzePrepared(request, resources)` 沿既有 `ExtractionOutcome` 返回终态，仅借用 caller 已准备的资源。decoder 在借用结束前关闭，prepared owner 仍由 caller 关闭。默认 `KernelExtractors.extract` 与无参 `KernelAnalyzer` 使用空规则集，不隐式启用 Code。

## 在本分支验证

合成测试只验证所列指令序列。BTI、PAC 和 AUT 的三个测试编码只检查固定 SLEIGH 语言的零效果输出，无法证明返回地址认证或完整架构语义已覆盖。真实镜像中的运行时补丁和隐藏控制流仍需单独验证。

```sh
./gradlew :engine:test --tests '*Code*Test' :engine:sleighTest :engine:packagedSleighTest
```

engine 直接把仓内 Java SLEIGH 源码编译为 Java 17，并打包原已验证 SLA，无需下载上游源码或执行 runtime 裁剪。见[构建说明](../../CONTRIBUTING_ZH.md)和[来源记录](../../engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md)。调用者使用 Java 17+ 或 Android API 31+。

decoder 从有界包内资源流读取 SLA 并核对固定摘要。每次 open 独占 Java runtime、每窗口 context 与有界身份账本；close 在资源 borrow 结束前释放引用。正式路径不提取 native 库、不创建临时文件，也不调用 `System.load`。Ghidra runtime 源码使用 KSE 私有包，仅依赖 JDK。

Android 要求 API 31+；配置 SDK 37 和 `ANDROID_HOME` 后执行 `:android:assembleRelease`。AAR 携带consumer keep规则并依赖同版本Java engine；正式运行路径不使用NDK、ABI filter或`System.loadLibrary`。默认空规则入口仍不启用 Code。

独立 Maven consumer 使用标准发布和测试任务，命令见[维护者指南](../../CONTRIBUTING_ZH.md#本地-maven-与独立-consumer)。设备测试直接使用AGP的`connectedReleaseAndroidTest`，由维护者准备设备；Gradle不再创建或管理AVD。service keep由library提供，样例只保留自身smoke入口和测试框架所需名称。已有平台结果仍见[唯一计划](../plan/MASTER-PLAN.md)，旧自定义验证任务只保留为历史记录。

以上门验证合成向量、装载和资源生命周期，不替代真实内核或实体设备验证。
## 按首个原子事件选择变体

`OnFirstAtomic(event, child)` 等待当前路径上首个已建模原子事件：`EXCLUSIVE_LOAD`、`EXCLUSIVE_STORE`、`COMPARE_EXCHANGE`、`SET`、`CLEAR`或`ADD`。种类符合时从同一操作、同一状态执行child；已知不符时闭合无匹配，不搜索后面的同种操作。字段地址、输入和条件仍由child验证，分派本身不证明锁成功。

Java使用`CodePatterns.onFirstAtomic(event, child)`；Kotlin在函数规则中使用`onFirstAtomic(event) { ... }`。可把LL/SC捕获链包在EXCLUSIVE_LOAD分支、CAS链包在COMPARE_EXCHANGE分支，再用Any组合。包装器可位于前置捕获之后，继承捕获身份；child保持同scope的单一延续链。

未选中child时不创建其捕获条件域义务；选中后无法证明条件域仍为unknown。事件前的未知调用、等待、陷阱和预算停止仍保留。AtomicDispatch／AtomicDispatchExcluded记录分派，指令记录保留原字支持。排除分支结束当前前缀，选中分支执行完整指令效果。同host的指令变体不是独立来源。
`AtomicKind.ADD`匹配地址与一个增量输入；负增量按访问位宽的位向量表示，例如U32减一使用`u32(0xffffffffL)`。`CaptureAtomicResult`捕获更新前的旧值，不是相加后的值；后续同址读取仍为fresh。`AtomicEvent.ADD`可用于首事件分派。Java与Kotlin复用原有atomicAccess/captureAtomicResult入口，公共表达式仍只有U32/U64。STADD丢弃目标寄存器不等于把结果写入SP；Rn=31才是SP地址。当前只证明值/地址关系，不把不同acquire/release形式当作同步语义等价。
候选见证与执行域完整性分别报告：某个关系可以有SATISFIED见证，同时domainClosed=false。`ExecutionCoverage`逐项保留该关系域遇到的不同未知原因，同一原因重复出现只记录一次；资源/失败停止仍由`EvaluationStop`记录。顶层reason保留首因，调用者不能只看首因就认为没有其它阻塞。`byteOffset`仍是提取出的偏移值，不是失败指令地址。
### 显式私有内存条件域

Java 使用 `CodePatterns.withPrivateMemory(List.of(privateRegion(18, 0, 16)), relation)`，声明入口通用寄存器 18 所指的 16 字节区域。Kotlin 的函数规则块使用 `privateMemory(entryRegister = 18, byteOffset = 0, byteSize = 16)`，生成相同 AST。声明应放在捕获值的 continuation 外。

这是调用者选择的条件域，不是根据保存／恢复指令或配置推断出来的 ownership 事实。区域在根调用及其已解释 callee 内有效、独占且无异步修改；不同声明区域与普通栈互不重叠。其它指针不会自动判为不别名，也没有默认初始内容。

同根且范围内的普通写入可以供后续读取使用；部分覆盖使旧槽失效，可能别名的写入使私有内容失效。地址逃逸、越界、未支持的私有区域原子访问、未解释调用和异常仍保留具名 unknown。

报告的原规则 AST 保留 `WithPrivateMemory` 和区域声明。`code.declared_region_access_checked` 仅表示在声明域内检查了访问，不证明外部所有权前提。需要无条件完整性时，继续保留原无条件规则；旧请求默认不增加私有区域。

当前求解器尚未联合表达区域分离和地址有效性，因此依赖区域地址、且尚未化简为常量的分支、入口 guard 或捕获条件，会明确产生 `code.private_memory_condition_unproven`。普通已加载数据的条件不因此禁用。

### 有限范围分离

Java 使用 `withMemorySeparation(List.of(memorySpan(argument(0), 0, 8)), privateRelation)`，声明该普通内存范围与子规则的所有私有区域不重叠。Kotlin 在同一个函数规则块中调用 `privateMemory(...)` 和 `separateMemory(argument(0), byteOffset = 0, byteSize = 8)`，生成相同 AST。

声明必须覆盖实际访问的全部字节；长度差一个字节、部分覆盖或根对象不符，都不能据此保留私有内容。支持入口参数、入口系统寄存器和有映射依据的全局符号；读取定义的 `PointerLoad` 不是稳定入口根，暂不接受。

普通范围不会因分离声明获得私有所有权、初始内容或不可变性。共享原子写后的读取仍是 fresh；通过普通存储或原子更新值传播私有地址，仍产生逃逸义务。报告保留完整声明，并在采用时记录 `code.declared_separation_applied`，不把调用者前提写成已证明的别名事实。


### 按动态访问声明内存分离

`CodeMemorySpan` 继续描述稳定入口／全局根上的有限区间。对于读取结果构造的地址，使用 `CodeMemoryAccess(address, byteSize)` 和 `withAccessSeparation(accesses, child)`：仅对完整地址表达式匹配且访问宽度精确相等的操作，声明其与该调用的私有区域不重叠。它不声明一个跨读取保持身份的动态对象，也不覆盖区间内部其它起点。

```java
var access = CodePatterns.memoryAccess(
    CodePatterns.read64(CodePatterns.rootValue(CodePatterns.argument(1))), 8);
var conditional = CodePatterns.withAccessSeparation(List.of(access), privateDomain);
```

Kotlin 的同一函数规则构建器可写 `separateAccess(read64(rootValue(argument(1))), 8)`，并用已有 `privateMemory(...)` 声明被保护区域。地址模式不能包含待求 offset 或捕获引用，每次访问用独立的读取匹配状态。不同宽度、不同表达式或未知地址仍按可能别名处理；私有指针逃逸、未知调用、陷阱和原子结果语义不因此放宽。

CLI 节点为 `code_memory_access`（`address, byteSize`）与 `pattern.with_access_separation`（`accesses, child`）。实际写入使用声明时，报告记录 `code.declared_access_separation_applied`。这是调用者提供的条件域，不是分析器推导的 NoAlias；原规则和带额外前提的规则必须分别报告。
