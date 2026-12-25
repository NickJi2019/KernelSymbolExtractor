# Kernel Symbol Extractor 当前计划入口

## 当前授权更新（2026-12-23）

用户已明确授权一项隔离的 macOS SLEIGH/pypcode 实验：用同一个小型通用规则执行器验证普通值流、条件分支、跨函数 offset 关联和原子重试循环能否从现有 ARM64 机器字求解；按阶段先完成 PRIO，再扩展其余代表规则。执行器直接读取 pypcode 结构化 ops，规则仅作为声明数据；不按字段、case 或函数标签 dispatch，不把 expected offset 带入 solver。实验产物固定写到 `/Users/nickji/.codex/builds/KernelSymbolExtractor/evidence/sleigh-generic-rules-20261223/`，复用既有 pypcode 4.1.0 环境。验证范围是本地合成及现有 tests 向量，不代表真实 kernel、Android/JVM 或生产实现。生产源码与构建冻结；只更新本节和外部实验目录，保留已有未提交工作，不提交。

结果须带候选 offset、来源站点、证明关系与状态；语义缺失、预算耗尽或无法闭合时报告 incomplete。向量包含正例、offset 变化、寄存器改名/NOP、def-use/分支/错误 retry 反例，跨函数 offset 不一致反例和多候选保留检查。此前下方记录的逐字 lift 结果和设计草案为较早阶段材料，不表示本实验尚未开始，也不授权生产 API/JNI 变更。

用户随后将本轮目标收敛为回答通用执行器能否覆盖代表性规则关系，不要求完成完整证明；本次已实跑 PRIO、NORMAL_PRIO、CRED，尚未扩展 atomic retry。

## 当前实验状态（2026-12-23）

用户目前授权 macOS 本地三候选功能评估：SLEIGH/pypcode、VEX/PyVEX、Remill。只读复用同组现有 ARM64 vectors，不改生产后端；Android/JVM Java→JNI 探针暂停。pypcode 4.1.0 与 PyVEX/archinfo 10.0.9 已各完成同输入 25 组／73 次逐字 lift，但未实现/执行十五项规则。SLEIGH 的 SP_EL0 与普通值流可见，order/exclusive 有缺口；VEX 的原子表示更明确，但 SP_EL0 六个实例无效果（零优化级别复查相同），影响 PID/TGID/cred/seccomp/comm/atomic_flags 六项 current 来源。Remill 最终固定 v6.0.1＋LLVM 23.1.8＋实际新 XED 2025.06.08，修正旧 XED 缓存后仍在两个 LLVM fp16 intrinsic 上编译止步；未产出 CLI、未运行向量，不因此判断其语义较差或 macOS 不支持。功能上建议 SLEIGH 继续作为小型适配候选；VEX 须补 SP_EL0/helper 并核清固定包许可材料。本轮只收束本地实验，不选择生产依赖或宣布十五项规则完成。

完整需求矩阵、实际输出与未测边界统一记入 [macOS 本地 lifter 比较](../analysis/local-lifter-comparison_ZH.md)。原始输出和复跑脚本留在独立 evidence run `sleigh-feasibility-20261223`；初版外部 Gradle/CMake/JNI 探针仅作暂停材料。下面接口草案保留为讨论记录；用户后续已收敛为“小型公共语义层＋架构转换＋来源证据”的评估方向，不继续扩成完整编译器 IR，也未批准生产实施。

## 设计草案：十五项内置规则统一表达（L 级，设计-only，2026-12-23）

用户要求“按这个方向设计，让15项内置规则都用同一套通用规则表达，先给我看看规则定义和调用接口长什么样”。本节是接口与规则定义草案，待独立审查及用户明确实施批准；不修改生产代码、不构建、不提交，保留既有 API/JVM 未提交成果。范围仅为现有 member-offset 规则，不扩为任意程序语言或新 provider 框架。

### 普通调用与少量定义入口

普通调用保持现有形状：

```java
var extractor = KernelExtractors.withCodeRules(CodeRules.builtin(), customRule);
var report = extractor.extract(sources, FactQuery.memberOffset("task_struct", "prio"));
```

`builtin()` 返回十五项普通规则数据，和 caller rule 进入同一执行器。`withCodeRules()`／replace／append 语义不变；规则不持有 ArtifactSource、PreparedResources、Image offset、decoder 或 callback。每次 extract 仍阻塞、调用拥有资源并在返回前关闭；高级 prepared API 的 caller owner 不变。BTF／Symbol／Code 多 provider 候选和冲突不被规则覆盖。

以下为拟议 Java 签名，不是已实现 API。`FunctionRef`／`OffsetVar`／`Expr<T>`／`Read<T>`／`Write<T>` 是不可变 typed 对象；Read<T> 同时实现 Expr<T> 与 EventRef，ValueVar<T> 实现 Expr<T>，Write<T> 实现 EventRef，因此 load 结果可直接参与表达式或作为证据站点引用。`Bits32`、`Bits64`、`Address`、`ByteOffset` 区分位宽、地址和成员位移。示例省略重复 static import，仅使用直接 factory，不增加 mutable builder/session。

```java
MemberOffsetRule CodeRules.memberOffset(String type, String member,
        OffsetVar output, RulePattern proof);
FunctionRef function(String symbolName);
OffsetVar offset();
<V> ValueVar<V> value(FunctionRef scope, ValueType<V> type);
<V> Read<V> load(FunctionRef f, Expr<Address> address, ValueType<V> type, MemoryOrder order);
<V> Write<V> store(FunctionRef f, Expr<Address> address, Expr<V> value,
        ValueType<V> type, MemoryOrder order);
RulePattern all(RulePattern... clauses);
RulePattern any(RulePattern... alternatives);
RulePattern present(EventRef... events);
<V> RulePattern returnsAll(FunctionRef f, Expr<V> valuePattern);
RulePattern samePath(EventRef... events);
RulePattern before(EventRef first, EventRef second);
RulePattern distinctPhysical(EventRef... events);
```

表达式直接 factory 包括 `add/sub`、`bitAnd/bitOr`、`signExtend/zeroExtend`、`extract/concat`、`asAddress`，有宽度与 operand 类型校验。函数输入是 `entryValue(f, register, type)`，系统寄存器输入是 `readSystemRegister(f, register, type)`；`entry(f,0)` 仅展开为 `asAddress(entryValue(f,0,U64))`，内置定义的 `current(f)` 仅展开为 `asAddress(readSystemRegister(f,SP_EL0,U64))`。通用 IR 没有 task/current/cred/pi_* 操作。register read、load 等操作节点同时携带可绑定的 producer/site，表达式复用会保持同一个 witness 的引用关系，而非只比较显示名称。

函数引用的字符串只是真实符号名称，不是变量 id。函数内 value／site／root 按 FunctionRef 与量词 scope 绑定；规则级 OffsetVar 可跨函数 join，跨函数 value/root 不允许靠相同变量名或相同数值当成同一实例。规则冻结时校验 scope／类型，内部按首次结构引用做 alpha 归一化，保留同一绑定复用与不同绑定的区别。CodeRuleSet 仍只去重结构相等或绑定改名等价的定义，不承诺任意语义等价，不公开编号或 hash。

### 三个完整定义示例

PRIO 的“加载、减立即数、所有正常返回”组合；不要求固定三个相邻指令：

```java
var f = function("task_prio");
var d = offset();
var bias = immediate32(f);
var loaded = load(f, add(entry(f, 0), d), U32, PLAIN);
var prio = CodeRules.memberOffset("task_struct", "prio", d,
        returnsAll(f, sub(loaded, bias)));
```

`returnsAll` 的 instruction/value 模板在每个被量化返回内匹配局部 witness，输出 d 保持规则级绑定；同一局部 witness 不得跨不兼容量词 scope 偷渡引用。它要求每个可达正常返回有对应 def-use 证明；`immediate32` 匹配输入指令的立即数，不塞入 120 或字段 offset 常数。不存在默认 `unique(d)`：同一规则产生多个满足定义的 d 时，全部保留为候选，由现有报告表达冲突。局部 site 唯一性若是某项关系的必要条件，应明确量化 site 集合，不当成全局候选过滤器。

CRED 的跨函数、三独立站点同 offset 关系：

```java
var c = function("commit_creds");
var p = function("prepare_creds");
var d = offset();
var taskC = current(c);
var a = load(c, add(taskC, d), U64, PLAIN);
var b = store(c, add(taskC, d), value(c, U64), U64, RELEASE);
var z = load(p, add(current(p), d), U64, PLAIN);
var cred = CodeRules.memberOffset("task_struct", "cred", d,
        all(present(a, b, z), distinctPhysical(a, b, z)));
```

commit 两次访问复用同一 source-root witness；prepare 的 root 属自己的函数 scope，只有 d 被共享，不声明两次调用的 task 实例相同。这里是三个存在性站点的关系，不附加全函数 closedFlow 或所有访问必须同一执行路径；若要证明“仅这三处”需另显式要求对应覆盖域。

TASKS 的 loaded-pointer 间接写入关系，证明不是只有 load-return/call 两种模式：

```java
var f = function("__unhash_process");
var d = offset();
var task = entry(f, 0);
var next = load(f, add(task, d), U64, PLAIN);
var prev = load(f, add(task, add(d, bytes(8))), U64, PLAIN);
var a = store(f, add(asAddress(next), bytes(8)), prev, U64, PLAIN);
var b = store(f, asAddress(prev), next, U64, PLAIN);
var tasks = CodeRules.memberOffset("task_struct", "tasks", d,
        all(present(next, prev, a, b), samePath(next, prev, a, b),
            before(a, b), distinctPhysical(next, prev, a, b)));
```

这里 8 是声明的双向链表相邻指针间距，不是提取出的 task_struct offset；d 始终来自输入访问。读出的值作为后续地址／写入值复用，因此执行器必须证明 def-use、地址 root 和路径兼容；不依靠 PC 数字大小冒充执行顺序，不强制两个独立 load 的固定排列。

### 十五项都由同一操作／关系集展开

| 规则定义数据 | 通用表达组合 |
|---|---|
| prio | entry root＋load32，sub immediate，所有正常 return 的值来源 |
| seccomp | sysreg root＋load32，return32；声明 mode 子字段相对 seccomp 为零子偏移 |
| real_cred | entry＋address add，acquire load64，copy/cast，return64 def-use |
| cred | 两函数三 load/release-store 站点，d join、root scope、物理独立性 |
| normal_prio | 两个不同 d 的 load32、compare／条件分支、第一值流向第二地址的 store32；对应路径和覆盖域 |
| pi_blocked_on | entry X1 值流向 entry X2＋d 的 store64，显式局部 store 唯一性 |
| pi_top_task | load64 与 store64 的同 root/address，store 值来自 entry X1（copy 可穿透），局部读写唯一性 |
| sched_task_group | 未调整 entry X0＋d 的 store64，显式在 task-root 写集合内唯一，不全局封禁未知块 |
| pi_lock | entry＋d 形成 compare-exchange32 地址，acquire order，producer→atomic 的 def-use/order |
| comm | sysreg root＋d 的地址作为绑定目标 call 的 X1；目标符号和调用前缀 scope |
| pi_waiters | entry X0＋d 的地址作为 rb_erase call 的 X1；规则中可显式声明 unshifted immediate add 编码约束 |
| pid | signed load32→signExtend64，另一 load32→zeroExtend64→shift32，与 OR/concat 的 low 部分同源；guard 与正常/常量返回分支 |
| tgid | 与 PID 共用同一 packed-return 组合，输出 high/shifted 源的 d；两个 d 不混绑，peer site 独立 |
| tasks | 上例：双 load、loaded-pointer 上两 store、相邻 pointer 间距、同路径/来源和物理独立性 |
| atomic_flags | sysreg parent load64 的 bit0 条件；child entry＋相同 d 的 exclusive load→OR mask1→exclusive store，status!=0 的 retry backedge与相同地址／值来源 |

表中的函数名、成员名、bit0／32／相邻指针布局等是领域配方数据；加载、值传播、原子、循环与证明算法不按这些名字或 CodeMemberRelationId 分派。PID/TGID 的 packed 关系表达为两源和位操作，不新增 PackedPid 节点；原子用通用 compareExchange／loadExclusive／storeExclusive、memory order、branch/retry-edge 关系，不新增 AtomicFlagsWitness 节点。branch 条件、same-path／before／dominance、loop header/backedge 与循环 carry/value、局部 absence／site-cardinality 都是有界 CFG 上的声明式查询，不能定义用户可执行的循环体或回调。具体缺少的 lift/alias/分支语义返回 incomplete，不暗藏固定八/十一指令序列。

### 执行、覆盖与旧路径退场

一个执行器统一完成 typed effect lifting→有界 CFG/def-use/值域事实→规则关系求值→候选与 evidence。沿用现有预算、中断、decoder 与资源 owner，不引入任意脚本、插件执行器或新运行服务。已有寄存器/地址 producer 跟踪、raw/typed parity、物理 site、call ABI 与 frontier 可复用；新增算术/位操作、分支条件、alias、循环/原子语义按通用操作实现，不增加每字段 bool。

覆盖按义务量化域计算：存在性 present／调用前缀不因无关后继 unknown 被无条件毒化；returnsAll 需要所有可达正常返回覆盖；absence／局部唯一性需要所查询范围闭合；exclusive retry 需要对应循环/状态路径闭合。未知只在可能影响该关系时阻止该义务，不能把没有观察到当已证明不存在。预算耗尽、未决别名/间接控制流保留 unknown/incomplete，多个 offset 与冲突不吞并。本设计不宣称任意程序分析完备。

现 BuiltinCodeRule／BuiltinCodeProof／CodeProofObligation 的专用 dispatch 与 CodeMemberRelationRecipes/Coordinator 专用 solver 退场；builtin 与 caller 共用 MemberOffsetRule/RulePattern。ReturnedLoad／CallArgumentAddress 保留为展开到同一 RulePattern 的便利 factory，不保留第二执行器。若保留旧按 id 的高级调用，只允许 id→普通规则数据与结果标签的薄适配，不绕过统一求值。CodeMemberRelationResult 的 valid<Field>Candidate 语义分支移除，旧 DTO 只保留必要类型／坐标／引用形状一致性；需要的通用关系在执行时验证一次，报告记录冻结规则引用、绑定/物理 witness 与覆盖状态。DTO 构造和 merge 不重跑完整数据流、无完整 proof replay/certificate/hash 框架；merge 继续候选/证据投影。涉及旧高级构造形状的 0.x 破坏需在实施时明示，不增加庞大兼容层。

参考已核对的 [Ghidra p-code](https://ghidra.re/ghidra_docs/languages/html/pcoderef.html) 的通用指令语义与数据流分层，以及 [Soufflé tutorial](https://www.souffle-lang.com/tutorial) 的 facts/关系查询：借鉴职责与声明式组合，不引入依赖、其全部语言或无界 arithmetic functors。drgn/CLE/Volatility 仍定位为输入/类型/证据领域对照，不充当本规则执行器。当前状态：设计草案，待独立审查与用户看过具体接口后批准；未实施。先进行 macOS 本地 pypcode/SLEIGH 功能评估；十五项能力方案仍等实验结论，不扩展实现。

## 已完成批：公共 API 职责分包与 JVM decoder 接入（L 级，2026-12-23）

用户要求“未接上的 jvm 也接上”“api 里面怎么还有一大坨平铺的东西”。本节设计经非作者最终审查 PASS（0 阻断／0 重要项）；用户明确批准“先整理 API 分包，再接上 JVM，按这个方案实施”。API 迁移和 JVM 接入均已完成，其实际验证记录在本节后续状态中；不将当前 lifter 实验当作该生产实现的替换、发布或提交。上一批内部职责整理已完成，未提交变更继续保留。先确定公共类型最终 FQN，再单独实施 JVM adapter，避免对共享 decoder 重复迁移。本轮不重做查询模型、不增加 DSL、不修改取消／资源生命周期，不为分包更改 sealed 或引入 JPMS。

### API 迁移前基线与边界

迁移前 API 源码 195 份：根级 185 个类型文件与 1 个 package-info，`id` 1 份，`internal` 8 份。根级有 180 个 JVM-public 类型（包括隐藏 bridge），5 个 package-private 实现 helper。样例真实调用同时用到 prepared resource、FactQuery／AnalysisRequest／CombinedFactReport、CodeRuleSet；现有 `api.*` wildcard 把这些不同任务混在一起。

本批根级保留 20 个跨能力通用数字、终态／异常和 producer identity 类型，其余按下表职责归位。root overview 给任务导航；不增加 `model`／`common` 容器包，不按每包类数分配。`resource` 统一“从什么输入、读哪些 bounded bytes、准备后谁拥有资源”；`fact` 统一“问什么、得到什么、证据如何闭合”；`code` 统一“指令、规则描述、证明与诊断”。不是把 parser 或执行 provider 放到公共 API。

### 完整类型迁移表（已批准，API 批已实施）

表中名称均为现有文件；原路径统一为 `engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/<Type>.java`，目标包保持同一 Java source root，目录与包一同迁移。嵌套类型随外层迁移，不提升为新顶层类。以下 185 个类型一一覆盖，无重复或漏项。

| 目标包 | 职责／选择理由 | 现有类型 |
|---|---|---|
| `api`（20） | 保留跨能力共用原语、泛型终态、异常及构建身份；保留其现有 FQN。 | `ModelConstructionException`, `UInt64`, `CheckedInterval`, `AddressSpace`, `Endianness`, `OffsetBase`, `ScalarWidth`, `SectionRelativeAddress`, `ExtractionOutcome`, `ExtractionFailure`, `CancellationReason`, `FailureStage`, `RejectionStage`, `KernelExtractionException`, `KernelExtractionCancelledException`, `KernelExtractionPhase`, `KernelExtractionTerminalKind`, `ExtractorBuildIdentity`, `DistributionKind`, `SourceTreeState` |
| `api.resource`（27） | 源描述、bounded byte 读取、preparation 与 owner-backed views；sealed 和包内 lifecycle 家族共置。 | `KernelResource`, `Arm64Image`, `BtfTable`, `SymbolText`, `ElfSymbolTable`, `ElfCodeRegion`, `ElfDataRegion`, `FdtBlob`, `IomemText`, `EmbeddedKallsymsTable`, `PreparedResources`, `PreparedResourcesAccess`, `ResourceOrigin`, `ResourceAttempt`, `PreparationOutcome`, `ArtifactSource`, `ByteChunk`, `KernelInput`, `KernelSource`, `SourceKind`, `SourceState`, `DetectedFormat`, `BtfTarget`, `ArtifactConversionOperation`, `ArtifactConversionStep`, `CoordinateMapping`, `StaticDataInput` |
| `api.fact`（54） | typed query/value/report/evidence 与完整图验证；layout／initialized value 是事实值，不专属于 BTF。 | `AnalysisRequest`, `FactQuery`, `FactValue`, `FactValueType`, `FactValueRules`, `FactKind`, `FactScope`, `FactReport`, `ProviderFactReport`, `CombinedFactReport`, `CombinedFactReportProjectionBridge`, `FactEntry`, `FactResult`, `FactAttempt`, `FactState`, `FactResolution`, `FactEvidence`, `CandidateEvidence`, `RecoveryEvidence`, `RecoveredCandidate`, `ValueCandidate`, `EvidenceMethod`, `EvidenceFamily`, `EvidenceLocation`, `SupportObservation`, `SupportingFact`, `DependencyLink`, `DamageObservation`, `DamageRange`, `RecoveryStatus`, `ViewProvenance`, `ViewTerminal`, `ContributionRole`, `SourceAttempt`, `ProviderAttempt`, `ProviderKind`, `ProviderSelection`, `ProviderTerminalState`, `VerificationPolicy`, `VerificationLevel`, `ExtractionDiagnostic`, `DiagnosticSeverity`, `LayoutType`, `LayoutShape`, `LayoutMember`, `InitializedValue`, `MemberResult`, `PhysicalRange`, `FactGraph`, `SupportStructure`, `ProbeSpec`, `CheckedExpression`, `ProviderProbeCatalog`, `ValueConstraint` |
| `api.code`（48） | 指令与规则／证明描述、call-argument 和 member-relation 合同；同一 Code 能力家族，不包含 native 实现。 | `Aarch64Instruction`, `BuiltinCodeProof`, `BuiltinCodeRule`, `CodeAccessObservation`, `CodeAccessShape`, `CodeAddressMapping`, `CodeCallArgumentCandidate`, `CodeCallArgumentDiagnostic`, `CodeCallArgumentEffect`, `CodeCallArgumentGrade`, `CodeCallArgumentQuery`, `CodeCallArgumentRegister`, `CodeCallArgumentReport`, `CodeCallArgumentSite`, `CodeCallArgumentSiteState`, `CodeCallArgumentTerminal`, `CodeCallFunctionWindow`, `CodeCallSymbolBinding`, `CodeFunctionRequirement`, `CodeFunctionWindow`, `CodeInput`, `CodeMemberRelationCandidate`, `CodeMemberRelationId`, `CodeMemberRelationQuery`, `CodeMemberRelationReport`, `CodeMemberRelationResult`, `CodeNumericProof`, `CodePatterns`, `CodeProofObligation`, `CodeRange`, `CodeRelationDiagnostic`, `CodeRelationStatus`, `CodeRelationSymbolEvidence`, `CodeRelationTerminal`, `CodeRelationVerification`, `CodeRule`, `CodeRuleObservation`, `CodeRuleSet`, `CodeRules`, `CodeScanSummary`, `CodeSemanticConfidence`, `CodeSymbolBinding`, `CodeSymbolEvidenceSupport`, `CodeWordRecord`, `EntryArgument`, `MemberOffsetRule`, `MemberTarget`, `OffsetPattern` |
| `api.btf`（5） | 独立 BTF 材料、转换输入与转换终态；owner-backed BtfTable 仍属 resource。 | `BtfData`, `BtfDataFillBridge`, `BtfInput`, `BtfMaterial`, `BtfConversionOutcome` |
| `api.symbol`（8） | 符号选择、文本／坐标分类、输入和记录；owner-backed SymbolText 仍属 resource。 | `SymbolInput`, `SymbolRecord`, `SymbolSelection`, `SymbolFilter`, `SymbolCategory`, `SymbolNeighborDirection`, `SymbolSource`, `SymbolAddressCoordinate` |
| `api.devicetree`（5） | detached child/view selector 与 DeviceTree 流记录；owner-backed FdtBlob 仍属 resource。 | `DeviceTreeChild`, `DeviceTreeLocation`, `DeviceTreeRecord`, `DeviceTreeRecordSink`, `DeviceTreeView` |
| `api.provider`（8） | caller 提供 provider 的 SPI、调用描述与跨能力流账本；内部 provider 实现不在此处。 | `KernelEvidenceProvider`, `KernelStreamingProvider`, `ProviderCall`, `KernelRecord`, `KernelRecordSink`, `AnalysisSummary`, `ProviderSummary`, `RecognitionCall` |
| `api.probe`（8） | 现有 recognition/probe 兼容调用与结果合同；不将兼容对象再并入新的 typed fact 核心。 | `ExtractionRequestSet`, `FactRequirement`, `ProbeLookup`, `MemberOffsetResults`, `SourceProbeResult`, `ProviderObservation`, `SourceReport`, `ProviderReport` |
| `api.internal`（2） | 仅同版本校验实现；不是新增调用者工具 API。 | `ModelSupport`, `MergeCheckpoint` |

现有 `api.id.StableCode` 及 `api.internal` 八份校验实现（AnalysisRequestAdapter、EvidenceIndependence、MergeValidationBridge、PreparedStaticDataReportValidator、ProviderReportContractValidator、QuerySemantics、ReportContractLimits、RequestContractValidator）保留包名并更新精确 imports。根 package-info 改为导航，各职责包增加与实际合同对应的简短 overview。没有新 Maven API classifier 或独立 API module。

### Sealed、包内访问与依赖取舍

当前是 Java 17 unnamed module；直接 permitted 子类型须与 sealed 父类型同包，子包也不算同包。以下四组全部共置，不靠移除 sealed、包装类或新增 module-info 绕过：[JLS 17 §9.1.4](https://docs.oracle.com/javase/specs/jls/se17/html/jls-9.html#jls-9.1.4)。

- `resource`：KernelResource 与 Arm64Image、BtfTable、SymbolText、ElfSymbolTable、ElfCodeRegion、ElfDataRegion、FdtBlob、IomemText、EmbeddedKallsymsTable；PreparedResources／PreparedResourcesAccess 同簇保留构造、owner/sourceOffset、read/admit/release 的包内权限。
- `fact`：FactReport／ProviderFactReport／CombinedFactReport；FactEvidence／CandidateEvidence／RecoveryEvidence。
- `code`：CodeRule／MemberOffsetRule／BuiltinCodeRule。其余 sealed 家族的直接实现均嵌套于现有外层，整体迁移，不拆 FactQuery／FactValue 的嵌套成员。

必要可见性变化仅有 `ModelSupport`：移动到 `api.internal`，class 与 `require`、`requireString`、`requireSymbolText`、`requireFactKey`、双参数 `copyList` 设为 JVM-public、class 标注 `@hidden`，供分包后构造校验调用。三参数 copyList 与 MergeCheckpoint 保持同 internal 包内访问；不对 caller 暴露 checkpoint 合同。FactGraph 与 SupportStructure 留 fact 包，仍 package-private；全部九个结构比较 caller（含 LayoutType／LayoutMember／InitializedValue／MemberResult）同簇，不为拆包复制图算法。CodeSymbolEvidenceSupport 与其两个 caller 留 code 包、保持 package-private。BtfDataFillBridge 随 BtfData 到 btf，`fromOwnedBuffer` 不放宽；CombinedFactReportProjectionBridge 随 CombinedFactReport 到 fact，构造不放宽。ByteChunk 当前 private constructor／public copyOf，可随输入读取家族移动，不需要扩大构造权限。

包表示查找与共同修改职责，不表示可独立发布的 module。根原语／终态以及迁入的 ModelSupport／MergeCheckpoint 不依赖领域包；不能将这一点推广为整个 api.internal。既有八份 validator 仍依赖 fact／probe／code／resource，领域构造亦调用相应校验；保留这一现有同版本互依，不为迁包重写验证拓扑。必须明确保留的既有对象互参为：fact↔code 的 proof/dependency 闭包（CandidateEvidence.codeRule→CodeRuleObservation.dependencies→SupportingFact.result→FactResult.evidence）；fact↔symbol 的 selector/category 与 SymbolRecord.evidenceLocation；resource→fact 的 prepared kallsyms locator evidence 与 StaticDataInput facts，加上 fact→code→resource 的映射证明。provider 的 KernelRecord 汇合这些合同，CodeScanSummary 又引用 ProviderSummary。它们均在同一 engine artifact 同版发布，不冒称严格包 DAG，也不为消除这些边建立 adapter／通用抽象。此代价是 Code 或 Symbol schema 变更仍可能影响 fact 构造校验；收益是保持现有 typed object 与证据完整性语义，避免把此次整理扩为模型重设计。

### 兼容影响、调用者路径与验证

165 个根级类型文件迁出，其中 160 个当前 JVM-public（包括隐藏 seam）；其 FQN 与嵌套二进制类名改变，公共门面的参数／返回值 descriptor 随之改变。旧 caller 不只需要修 imports，也必须重新编译；已有反射名称与 caller 自有 serialization 存储的类名需由 caller 升级。本库不定义 wire serialization，亦不提供双份 sealed 家族或隐式兼容 adapter。保留根级 20 类型与顶层 KernelResources／KernelAnalyzer／KernelExtractors／KernelScan 的名称和方法行为，但不能声称二进制兼容。正式发布按 0.x 破坏变更升版本、release notes 明示，不覆盖已发布版本；本设计不冻结具体下个版本号。

提案中的真实调用示意（`selectedResources` 来自仍打开的 PreparedResources，并由 caller 选择；不是新的 library 方法）：

```java
import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;

var query = FactQuery.memberOffset("task_struct", "prio");
var request = AnalysisRequest.of(query);
ExtractionOutcome<CombinedFactReport> outcome =
        analyzer.analyzePrepared(request, selectedResources);
CodeRuleSet ruleDescriptions = CodeRules.builtin();
```

实施分批：先移动合同和必要 hidden 校验入口，再同步 engine／Android 与测试，最后文档和 isolated samples。逐批不改方法主体、数据验证或资源顺序。精确同步 current build 的 FactValue source guard 特许路径、API source glob／jdeps 临时 jar 选择、反射/JDI名称、source/Javadoc路径断言与 JNI adapter 的 Java DTO imports；历史计划正文不替换。专属测试跟包、跨能力测试保留。验证先 compile 闭合，再 full engine／Android host、source boundary／jdeps、两端 Javadoc与source archive、Java／Android isolated Maven consumer；不以迁包代替真实 decoder load 或设备验证。设计与最终实现都需非作者审查；本节状态为非作者设计审查 PASS／用户明确批准，API 批实施、适用验证及最终非作者实现审查 PASS（0 阻断／0 重要项）；JVM 批源码及文档最终只读审查 PASS（0 阻断／0 重要项），适用验证完成。

### 主参考的真实对照与限度

- [Parnas](https://www.cs.lafayette.edu/~gexia/cs301/resources/parnas.html) 与 CCP/CRP：owner-backed resource 与其隐藏构造／访问共置，事实图值／验证同簇；不是按 pipeline 的输入／处理／输出把同一对象关系切断。Code rule sealed 家族保持共同变化；不按名称前缀把 BtfTable 从 resource owner 拆走。[Packaging conventions](https://www.cambridge.org/core/books/abs/elements-of-java-style/packaging-conventions/32C09FB490DB1C9F42094D58278914E8) 对共同使用、共同变化的类型共置提供对照，但不作为新增强制类数规则。
- [Android API guidelines](https://source.android.com/docs/setup/contribute/api-guidelines)：从真实 Java caller 出发验证可用性与测试，平台 native detail 不穿入 generic 合同；其 android 平台包层级不是本库现有 mutually-linked 证据模型已无环的证明。[Google Java Style](https://google.github.io/styleguide/javaguide.html) 用于包／源路径／单顶层类型与显式 imports，不把格式规范误当职责设计。[looking-for](https://google.github.io/eng-practices/review/reviewer/looking-for.html)、[standard](https://google.github.io/eng-practices/review/reviewer/standard.html)、[small CLs](https://google.github.io/eng-practices/review/developer/small-cls.html) 映射为先审兼容破坏与读者体验、分批闭合，不借整理引入未来框架。
- [drgn API](https://drgn.readthedocs.io/en/stable/api_reference.html) 的 Program／Type／Object 按能力与类型关系组织，支持将 layout／initialized object 作为语义值，而非绑定到 BTF parser；其 Python API 无 Java sealed／包内访问约束，不能照抄一平铺 namespace。[CLE Loader](https://api.angr.io/projects/cle/en/latest/api/loader.html) 将加载／内存与 backend 表示区分，对应 resource/preparation 与领域查询；其可重定位进程地址空间和 Python backend 插件不等于本库 caller-owned prepared resource，不直接复用库。[Volatility 3 interfaces](https://volatility3.readthedocs.io/en/stable/volatility3.framework.interfaces.html) 将 layers／objects／symbols／plugins 的扩展合同按职责分开，支持让资源读取与领域事实保持读者可辨；其可配置上下文、可写 memory layer 和插件框架并非本库不可变终态报告，不照搬 Context／configuration 层。三者语言、运行模型、依赖规模不适合替代本次 package migration；本批不复制代码或引入新许可。
- [LWJGL](https://github.com/LWJGL/lwjgl3)、[JavaCPP presets](https://github.com/bytedeco/javacpp-presets)、[sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) 仅用于随后 JVM adapter 的 native artifact／loader／平台能力边界对照；不据此增加 API/decoder-core 制品、下载缓存或通用运行框架。

### API 批实施结果与当前验证

165 个主类型文件已按表迁移，根级保留 20 个通用类型；新增八个职责包 overview，当前 API 源码共 203 份（194 个类型文件与九个 overview）。21 个专属测试文件跟包；全局 ApiSurfaceTest 保留根包，其七项 BTF composition 白盒测试与专用 helper 原样提到 resource.PreparedResourceCompositionTest，拆前／拆后共 20 个测试方法，方法正文无变化。跨能力测试继续使用共享 test fixture，只有 test-only fixture 访问闭包调整；生产中仅已批准 ModelSupport 五项入口与 class 扩为隐藏 JVM-public。

编译闭合实际通过：engine main／test，Android release／debug host／instrumentation Java，6s、35 actionable（10 executed／1 cache／24 up-to-date）。预检日志保留了 wildcard 拆分后遗漏 shared fixture、后迁测试通用类型 imports、resource 白盒测试包内访问的编译失败；后者通过测试职责提取关闭，未放宽生产权限。统一门首次在测试前因 KernelExtractor 的两项 @throws-only imports 遗漏止步，只恢复两项 imports 后继续；不计作全套测试失败。

| API 批适用门 | 实际结果 |
|---|---|
| 首轮完整 engine | 1,102 total：1,057 passed／3 failures／0 errors／42 skipped，6m03s。三个故障注入测试未命中迁移后的 ByteChunk；84 fresh XML 完整保留。 |
| 定点补测 | ByteChunkAllocationAgent 的内部类名与方法 descriptor 更新到 resource；注入／断言语义保持。仅三项失败方法重跑：3 passed／0 failures／0 errors／0 skipped。未重复其余 1,057 个已通过测试。 |
| Android host | 34 total：31 passed／0 failures／0 errors／3 skipped。 |
| 源码／API-only jdeps | 203 API／83 engine 文件通过；临时 API 检查 JAR 仅依赖 java.base，Kotlin runtime 的真实制品依赖不变。PreparedResourcesAccess 两项精确 guard/doc 路径跟随迁移，无整包白名单放宽。 |
| 文档／源码／runtime archives | engine Javadoc 501 entries、Android 47，internal HTML 均为 0；三个隐藏 bridge 页均无，八个领域 overview 存在。sources 保留隐藏实现；runtime 185 个映射类型均在最终路径，165 个旧 class 路径为 0。 |
| 独立 Java consumer | 本地 staging 固定坐标下 verifyExternalProviderAnalyzerContract／resolved artifacts 通过，child 10s。 |
| 独立 Android consumer | assembleDebug／assembleDebugAndroidTest／host tests／resolved artifacts 通过，child 35s；fresh host XML 17 passed／0 failures／0 errors／0 skipped。未执行设备 instrumentation。 |
| APK 条目／平台 API 检查 | 正常完成。sample 333 个 exact SDK methods、141 个无精确 SDK entry；instrumentation sample 104／27；不把“无精确 entry”声称为全部 SDK 覆盖。 |
| 补测与未达门总批 | exit 0，1m08s，79 actionable：37 executed／42 up-to-date。 |

原始证据 run `api-package-migration-20261223` 分别保留 `preflight/`、`engine-full-first/` 与 `followup/` 的实际日志／XML。首轮失败与补测严格分开；engine Javadoc 仍输出 100 条 warnings 上限，Android 3 条既有 warnings，另有 Gradle deprecation，不宣称告警清零或一次全绿。源码包路径与当前文档已同步，历史正文未批量替换；本批未 commit／push。当前在线 emulator-5554 为 API37／arm64-v8a，仅只读确认可用性，不算 API 批设备证据。API 已通过最终实现审查（0 阻断／0 重要项），随后由唯一 writer 实施 JVM 批；该批也已完成并通过最终审查，见下节。

### JVM 批实施与当前验证（2026-12-23）

新增 `:jvm`／`kernel-symbol-extractor-jvm` wrapper；engine 仍只持有中性 decoder SPI，不增加 decoder-core 发布物。唯一 Capstone Java JNI 声明与 C++／pin／license 放非发布 `decoder-shared` 源目录，由 Android 与 JVM 各自编译；两平台仅保留各自 loader／factory／service。首批仅声明本机 macOS arm64 支持；JVM 从固定 classpath native resource 复制到进程私有 temp 后 System.load，不新增 hash、持久缓存或下载；Android 与 JVM wrapper 运行时互斥，沿用 Discovery 现有多 factory 终态。JVM 后续批精确源码 owner（L 设计已审 PASS、用户已批准，API 批完成后实施）：

```text
decoder-shared/                 非 Gradle module，不发布
  src/main/java/.../internal/decoder/CapstoneAarch64Decoder.java
  src/main/cpp/decoder.cpp, CMakeLists.txt
  src/main/cpp/vendor/capstone-5.0.9.tar.gz, capstone-5.0.9.properties
  src/main/resources/third-party/capstone/LICENSE.TXT, NOTICE
android/src/main/java/.../android/internal/
  AndroidDecoderFactory.java, AndroidNativeLoader.java
jvm/
  build.gradle.kts
  src/main/java/.../jvm/internal/JvmDecoderFactory.java, JvmNativeLoader.java
  src/main/resources/META-INF/services/<existing Aarch64Decoder.Factory service key>
  src/test/                    JVM decoder native/loader integration
```

共享 Java 类由原 Android decoder 移动并删除平台 static load。由于 Android/JVM factory 跨包，CapstoneAarch64Decoder class 与生产 static open() 需要最小 JVM-public、class 标注 @hidden；这是同版本内部构造入口，不是 caller decoder API。构造器、nativePointer、三个 native 声明保持 private；openForTest、decodeForTest、decodeWire 保持 package-private，不公开 native/test seam，不增加 public loader SPI。既有 public decodeOne／close 仅继续履行中性 Aarch64Decoder 接口；wire／handle／thread／close 行为保持，三个 JNI 函数符号跟随唯一共享 FQN。测试访问也按职责迁移：Android host 的 CapstoneAarch64DecoderWireTest 与 Android instrumentation 的 CapstoneAndroidLoadTest 移到各自 source root 的 internal/decoder 包；新增 JVM native/fault 测试同属该包，因此可使用原包内 seam。平台 load 测试通过对应 public factory 先完成正常 load/open/close，再执行包内 fault seam，不放宽 loader。CapstoneNativeUnavailableTest 仍归 Android factory 包，并改测 AndroidDecoderFactory.open()，以观察真正的平台 loader 失败。两平台各自 sourceSet 编译同一 shared Java 与 CMake 输入，仅输出／解包到各自 module build；root shared provenance 校验唯一 pin，Capstone 仍仅开启 ARM64 静态链接至唯一 decoder.cpp。Android loader 在 open 时 System.loadLibrary，factory descriptor 与 AAR JNI ABI／legal 交付保留；通用 NOTICE 不再把共享实现误称仅 Android。JVM JAR 包含共享 class、`META-INF/native/macos-aarch64/libkernel_symbol_extractor_decoder.dylib`、Capstone legal，依赖同版 engine。root 当前硬编码两制品的 identity／POM 校验明确扩至三制品，不能只新增子项目。

JVM loader 建议为 class-private、synchronized lazy、每 classloader 一次：factory 构造不加载；仅 Mac OS X／macOS 与 aarch64／arm64 映射固定资源，其它组合在资源 I/O 前返回 NATIVE_UNAVAILABLE。提取到 createTempFile 后先注册 deleteOnExit，再 System.load 绝对路径，macOS 成功后尝试立即删除；不假称 native 库能卸载。不新增可配置搜索、hash、缓存或下载。缺资源／I/O／Linkage／Security 映射 NATIVE_UNAVAILABLE，OOME 映射 ALLOCATION_FAILED。System.load 成功即记录 Loaded 并继续 nativeOpen；临时 dylib 由 classloader／JVM 进程拥有而非单次调用拥有，注册退出清理，即时删除失败不改为 CLEANUP_FAILED 或再造 warning／cache，也不假装未加载后重试。只有资源读取／加载真失败才返回 typed failure，失败路径 best-effort 删除并保留首要失败。沿用既有 checkpoint／decoder owner；首次同步加载不承诺可立即中断，不新增 loader 异步框架。

JVM 批验证矩阵已完成：本机 macOS arm64 真实 JNI open／decode／close 与 fault；loader 缺资源／错误资源与 unsupported OS/arch typed 终态；两 wrapper service 互斥且 Discovery 多 factory 行为保持；Java isolated Maven consumer、同版传递依赖、POM／module metadata／sources／legal。共享 JNI 改 FQN 后另验 Android AAR ABI／load／最小既有 native 流，不以 host Java 编译替代；其它平台 NOT_RUN。API package 批和 JVM native 批分别给证据，不互相代替。

当前实际结果：`:jvm:test --rerun-tasks` 在 JDK 21／macOS arm64 退出 0，fresh XML 共 10 项（10 pass、0 fail、0 error、0 skipped）；包括真实 shared Capstone JNI load/decode/close 与 typed fault。`verifyObjectSourceBoundaries` 通过（203 API、83 engine 文件），`verifyApiJdeps` 检查 main JAR 的 public Java API classes，确认它们没有 `java.base` 以外的 JDK module dependency；这不是 engine 的完整依赖清单，engine 仍传递依赖 Kotlin stdlib。三制品本地 staging 的 `verifyPublicationMetadata` 通过，检查同版依赖、POM／Gradle module metadata、main/JVM JAR 资源、三份 sources/Javadoc archives 与 legal；没有发布到 Maven Central。`verifyIsolatedJavaConsumer` 通过并由 staged Maven 解析 main+JVM 同版制品；其 public caller 走 `KernelExtractors.withCodeRules(...).extract(...)`，得到唯一 usable 候选 offset 20，且证据含 `ARM64_DISASSEMBLY`。`verifyIsolatedAndroidConsumer` 退出 0，Android consumer fresh host XML 17/17 pass，debug 与 instrumentation APK 均组装成功并解析 staged 制品。

Android 原生证据单列：Android host/Release/AAR 门曾通过；instrumentation emulator `emulator-5554` 为 API 37／arm64-v8a。目标 native vector/lifecycle 方法通过（39 个 source vectors），控制流/原子/位移方法在把 assembler 证实不可编码的 `0x12407c22` 从 OTHER 预期改为独立 Undecoded 断言后通过；decoder.cpp 指令语义未改。曾执行的完整 connected suite 因本环境缺 runId／fixture staging 参数失败（XML 34 项，17 failures、0 errors、1 skipped），故不能记为整套设备 PASS；不作为 JVM gate 成功证据。当前平台外的 JVM OS/架构未运行。无提交或远程发布。

## 已完成批：按职责迁移内部实现（M 级，2026-12-23）

基线为 clean `main@13c702a`。用户授权按职责树逐类整理，并明确使用 IDEA 的真实重构功能；非作者设计审查 PASS 后实施。不修改公共 API 名称／签名、JNI、service descriptor 或 Maven 身份，不提交或发布。

以下职责映射已按审查结论实施。实施前逐文件核对了 69 份 internal 主源码及根包 helper：provider 持有查询、执行、证据和报告；input 持有源格式、容器、解压和准备；无 I/O 的 ELF byte codec 放 `format.elf`。Symbol 的六份源记录 parser／metadata／syntax 移入 `input.symbol`，五份查询／选择／协调实现移入 `provider.symbol`。FDT 的 grammar、header／structure validator、span／slice／error、vendor_boot／DTBO／ELF locator 及资源分类移入 `input.fdt`；overlay／schema interpretation／scan coordination 属 `provider.devicetree`。BTF、Code、StaticData、Physical 按实际 provider owner 迁移；CodeImageAccess 保留 Code policy owner，通用 Image 准备归 `input.image`，ELF 选择与目录归 `input.elf`。

`session` 的资源／账本／中断、`reconcile`、`bridge`、`identity` 和 limits 保留职责。`ObservationBatch` 迁到 session；`CodeRuleCoordinator` 迁到 provider.code；`FactTargetProjection` 迁到 reconcile。从 KernelAnalyzer 提取 DeviceTree 与 PhysicalLayout 的实际 provider 方法簇，analyzer 只保留准入、borrow、调度与账本。异常 transport／既有 resource-cancel factory 归 session，不复制状态语义。跨包只放宽必要的内部 glue 可见性，公共对象合同不扩展。

依赖方向为 facade／session orchestration → provider → input／API；input 不反向依赖 provider。既有 input/session 的 I/O failure coupling 本批不冒称已消除，也不为强制全包 DAG 新建框架。共享 borrow／checkpoint／composition map 仍由同一调用拥有；provider 不重新打开或关闭 owner。BuildIdentity 继续使用 analyzer 传入的原 ClassLoader 并在原时点读取。中性 Image access/result 家族只改名，所有 diagnostic、budget、读取顺序和失败优先级保持。

初期执行使用 IDEA 的真实 Move／Rename 并核对源码、引用与可见性。2026-12-23 用户明确以“算了别拿idea了，自己写bash挪吧”覆盖此前 IDE-only 执行约束，后续使用授权的脚本迁移、引用更新和必要方法提取，不再恢复 IDEA。当前状态：实施完成，非作者源码与职责图审查 PASS；适用编译、测试、API source boundary／jdeps 和 Javadoc 门通过。本批不宣称新增真实内核或设备支持。

### 当前实施与验证

用户最终授权命令行迁移后，已按上述职责表完成：50 份主源码职责路径迁移（含先前两个 IDEA Move），一个中性 Image 文件改名，23 份专属测试路径迁移；跨能力／门面测试保留原归属。KernelAnalyzer 的 DT 31 个成员与 PhysicalLayout 8 个成员分别迁入两个真实 provider 类，analyzer 保留准入／borrow／调度／账本。既有异常与 resource-cancel factory 4 个成员归 session；共享 source/provenance 逻辑未复制，DT 类仅保留两项单行私有泛型适配，避免反向调用 facade 或另建 helper 框架。

主实现、测试及 Android release 编译已通过（18s，15 actionable：4 executed／11 up-to-date）。初轮编译修复仅为迁移闭包：补回 import 清理误删的 Java enum imports、补 PhysicalLayout 原 ClassLoader 参数、补 DT 泛型适配、明确 parser integration test 的 provider schema import；不存在的 release unit-test 编译任务只属命令选择失败，不作源码结论。当前批验证结果如下，不引用下文前批 137／125 代替。

| 当前批验证 | 实际结果 |
|---|---|
| 首轮完整 engine suite | 1,102 total：1,059 passed／1 failure／0 errors／42 skipped，6m30s；唯一失败是 JDI test 的 ClassPrepare filter 仍指旧 facade owner。首轮 83 份 XML 与日志完整保留。 |
| 定点补测 | 只把该测试观察类更新为迁移后的 `internal.reconcile.FactTargetProjection`，断点方法、计数与行为断言保持；失败方法补测 1 passed／0 failure／0 errors／0 skipped。未重复已通过的全量 suite。 |
| Android host | 34 total：31 passed／0 failures／0 errors／3 skipped。 |
| Source boundary／jdeps | 195 API／83 engine 文件通过；API-only 临时检查 JAR 仅依赖 `java.base`。 |
| 两端 Javadoc | engine／Android JAR 分别 477／47 entries，internal HTML pages 均为 0；保留 engine 100 条上限输出与 Android 3 条既有文档 warnings，不声称清零。 |
| 补测与未到达门 | 单次补跑 exit 0，14s，39 actionable：13 executed／1 from cache／25 up-to-date。 |

当前原始证据以 `responsibility-migration-20261223` 标识，`engine-full-first/` 保存首轮 XML／日志，`followup/` 保存补测及 Android XML／日志。首轮失败不改写为整轮一次通过；无新增真实设备、镜像或发布验证。

当前 [模块／源码职责树与图](../reference/module-boundaries.md) 为本批结构权威。输入语法／容器不反向依赖生产 provider；测试按职责归位，保留少量跨 schema integration 显式引用。当前 guard 使用新 provider 精确路径，没有放宽为整个 provider 包；反射观察点随实际 owner 更新。公共 Java API、JNI／service descriptor、Maven 身份、borrow 与取消／失败优先级保持。

### 执行沿革

最初按用户要求使用 IDEA：两个声明 Move 与四个中性 Image 家族 Rename 确实完成并保存。目录 Move 试验未改 Kotlin package，已用 IDEA 撤回，不计为语义完成；历史计划用法从预览排除。其后 CUA 的 `input_required`／长 AX 连接和 IDE SaveAll 阻断被如实记录，未冒称完整迁移。用户后来授权 Hammerspoon；确认无既有 init.lua 后只加载 hs.ipc，权限及 AX 读取成功，文本输入经已聚焦 AX 控件读回验证，全程不以坐标鼠标操作。最后用户明确改用 bash，覆盖 IDE-only 约束；已取消未应用 Preview，后续脚本移动不冒称 IDEA 重构。不再恢复 IDE 或运行其 build。

IDE 产生的 rename 暂存状态保留；本批未手动 add、reset、restore、commit 或 push。历史正文未批量替换。下文的旧清理／真实输入记录属于前批证据，不代表本批已经完成验证。

## 前批：Maven 发布前结构与文档清理

目标是让调用者找到可用入口，让维护者分清模块、实现和发布边界。
本批不重做 API，不继续 Code 规则开发，也不执行 Maven 发布。

- [架构、发布与实施计划](kernel-symbol-extractor-plan.md)保留详细设计和历史验证。
- [直接调用与十五项规则的当前实现](kernel-symbol-extractor-plan.md#caller-multisource-rules)是该功能的权威说明；十五项均有 synthetic 公开入口正例，不等于真实内核全部可用。
- [模块与包边界](../reference/module-boundaries.md)记录现有 `engine ← android` 依赖和同版本内部 adapter 例外。
- [旧计划索引](previous-plan-index.md)完整保留先前的运行记录；它是历史，不是本轮状态表。

## 最新真实输入结论

已完成的 run `20261223T054842Z` 在 API 33／arm64-v8a Android 模拟器通过真实
native adapter 对一个 Android boot 输入执行直接提取，报告为 `COMPLETED`。
输入 SHA-256 为 `18003a5b5a371c7fdeab3a578f7240149139a62461cdd83f264894d2330d57d1`，
运行版本为本地未发布快照，请求修订 `sony-direct-all15-v1`。本轮仅重读既有证据，未重跑。

- 71 个查询中，十五项成员仅 `pid`、`tgid`、`prio` 有完整可用候选，且与事后参考比较一致；其余十二项不可用。
- 八个能够直接比较的 Symbol offset 均与参考一致；不将 caller 派生地址或业务字段纳入这一计数。参考配置未作为提取输入。
- harness 的 1 项测试通过只证明该次调用和记录完成，不是十五项成员全部通过，也不证明物理设备或完整内核支持。
- 十二项不足中，三项为 Symbol 依赖缺失、八项停在公共函数边界的 unknown effect、一项进入 SECCOMP 专用证明后不足。边界报告未保存具体未知指令类别，不能由已记录的窗口端点推断失败指令。

证据由该 run 的 `report.json`、`comparison.json` 和
`diagnostic-classification.json` 标识；报告 SHA-256 为
`00ed90cbc9b44f0a7644c42fd85831c57ea8b5cfe340c9f29ce8bf68ab780d85`。
这些既有记录与 synthetic 门、Maven 发布和设备验证分别解释。

## 本批变更与验证

本批文档整理按 M 级处理：README 保留首次依赖与直接调用，资源复用按任务放入
[指南](../guides/prepared-resources.md)，Code 合同放入
[参考](../reference/code-analysis.md)，物理布局只指向既有参考，避免重复维护。
新增模块参考只描述实际 owner、依赖方向和例外，不增加运行规则或模块。
这对应 Diátaxis 的任务／参考区分与小批评审；详细参考映射在模块参考末尾。
旧 README 的 `prepared-resources` 和 `comm-code-member-relation` 入口保留导航。

关联 S 级构建清理只把 engine 和 Android 的 Javadoc 排除模式统一为
`**/internal/**`，使内部桥接与语义实现不作为公共 API 文档交付。
源码包、运行二进制、公共类型名称、模块与 Maven 坐标不因此改变。
私有源码整理从 `ElfBtfLocator` 原样提取无 I/O 的 ELF section／unsigned／range helpers 到 `internal.input.elf.ElfSectionCodec`，使 `ElfSymbolParser` 依赖表示 owner；BTF 选择与读取、FDT domain 和现有 section directory owner 不改。删除无源码、测试、构建或反射引用的 `CheckedArithmetic`，历史审计保留。该 M 级设计经非作者只读审查后按最小依赖边界实施，公共 Java 包和模块保持。

源目录清理以 `rmdir` 移除已证为空的废弃 `api/src` 与误建目录树；
按既有仓库纪律删除 3,846 个经逐项 containment／非 symlink 核对的编号垃圾文件。
旧 `api/build` 的 56 份测试结果／报告和 `engine/bin` 的 129 份历史快照已按文件 SHA-256 核对迁出到持久证据目录；随后删除 1,080 份已核实的旧 API 生成文件及空目录，仓库中不再保留误导性的 `api/`、`engine/bin`。迁移清单 SHA-256 为 `c59e5571d358f76d1159b615d3064a4465c9059b2c0a6ce22b4448bc8ea95786`。

IDE MCP 已解析新 codec 并用调用层级确认 BTF 与 Symbol 两条实际调用链；三份生产文件和受影响测试 inspection 无 ERROR。IDE 定点构建成功，测试旧 constant 引用经 MCP patch 修正；初轮 extraction 发生于用户新增 IDE 指令之前，未声称由 IDE 完成提取。

验证：新增文档 31 处本地文件／anchor 链接、历史正文 byte-for-byte 保全、全树差异空白检查通过。首轮 Gradle 的 engine Javadoc JAR 已通过，但 Android Javadoc 因排除内部源码后缺少自身编译类而失败；定点加入 `compileReleaseJavaWithJavac` 的输出到文档 classpath 后，仅重跑失败与未到达的任务。

前批最终 JDK 21 定向门 exit 0（3m11s，25 actionable：10 executed／15 up-to-date）：

| 门 | 实际结果 |
|---|---|
| 四组原有 ELF／Symbol 测试 | 137 total：125 passed／0 failures／0 errors／12 skipped |
| 计数拆分（passed／failed／error／skipped） | ElfBtfLocator 19／0／0／1；ElfSectionDirectory 25／0／0／0；ElfVmlinuxPreparation 6／0／0／0；SymbolProvider 75／0／0／11 |
| API 源码边界／jdeps | 195 API／80 engine 文件通过；API-only 检查产物依赖仅 `java.base` |
| 两端 Javadoc JAR | engine 477 entries、Android 47 entries，`internal/` 页面均为 0；公开包 overview 存在 |
| 窄公共包例外 | ObservationBatch／BtfDataFillBridge／ChunkReader 页面及 KernelScan 五个隐藏方法均不出现在生成文档；运行时 codec／Android factory 类仍存在 |

12 项环境条件跳过不记为通过，没有另跑完整 1102 项套件。IDE 主源码与目标测试构建成功；后续对 Android 构建脚本执行 IDE build 时，该 IDE 的 JBR 缺少 `jlink` 导致环境失败，未改用户 IDE JDK 设置。显式 JDK 21 的 Gradle release 编译与 Javadoc 已通过，不能把这解释为 IDE Android 构建也通过。
原始日志分别为 `kse-release-cleanup-validation.log` 和 `kse-release-cleanup-validation-followup.log`；前者保留首轮失败，不被后者覆盖。六份原始材料（两份日志、四份当轮目标 XML）已逐文件 SHA-256 比对保存于持久 evidence run `release-structure-cleanup-20261223/validation`，未混入旧 BTF XML。Javadoc 仍有待补正文：engine 首轮报告 100 条 warning（输出上限口径，不声称穷尽），Android 报告 3 条默认构造器缺少说明的 warning；本批未声称全部 Javadoc 已补完。当前结果不证明 native 指令新增支持、真实输入未匹配项、设备或正式发布。

## 仍未完成

- ELF 专用 builtin 绑定、JVM 生产 native decoder、真实输入未匹配项的后续研究均不由本批关闭。
- Maven 签名、正式发布、物理设备和 downstream production 验收均未执行。
