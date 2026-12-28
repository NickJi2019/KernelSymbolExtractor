# 模块边界

[English](module-boundaries.md) · **简体中文**

此仓库包含四个 Gradle 模块。`:engine` 包含 Java API 和
Kotlin/JVM 实现。`:android` 提供面向 Android 的入口，并依赖于
`:engine`。`:cli` 是独立 Java 17 application，单向依赖 engine 与固定 Jackson Core；它拥有 JSON 文档、文件绑定和快照，不进入 AAR，也不新增 Maven 发布坐标。

`:cli-android` 只负责 API 31+ shell 的 DEX 打包与启动脚本，依赖 `:cli`，共用文档协议及执行实现；不依赖 Android facade，不发布 Maven artifact。

```mermaid
flowchart TD
    Android[Android application] --> Facade[Android facade]
    Facade --> Engine[Engine]
    JVM[Java or Kotlin/JVM application] --> Engine
    Shell[Android shell distribution] --> CLI[CLI JSON and file owner]
    CLI --> Engine
    Engine --> Run[ExtractionExecution]
    Run --> Prepare[Bounded independent source preparation]
    Run --> Progress[Read-only progress snapshots]
    Prepare --> Providers[Metadata and Code providers]
    Providers --> Ledger[Coordinator-only evidence ledger]
    Ledger --> Cleanup[Join workers and release resources]
    Cleanup --> Report[Terminal typed report]
    Report --> Select[Optional output selection]
    Report --> CLI
    Select --> CLI
```

同步和异步提取共用 `ExtractionExecution`。它限制同时处理的来源组数，并提供[只读进度快照](../guides/async-extraction_ZH.md)。
各工作线程分别借用和归还视图。只有协调线程写入证据，待工作线程退出、资源清理完成后再公布任务结果。

| 职责 | 入口或模块 |
|-----------------------------------------|----------------------------------------------------|
| 选择来源并获取有界视图 | `api.resource`, `KernelResources`（`:engine`） |
| 描述问题并检查答案 | `api.fact`, `FactQuery`, `FactReport`（`:engine`） |
| 执行或组合请求 | `KernelExtractors`（`:engine`） |
| 读取进度、请求取消和等待结果 | `api.execution.ExtractionTask`（`:engine`） |
| 增量读取选定输入 | `KernelScan`（`:engine`） |
| 实现提供者 | `api.provider`（`:engine`） |
| 向 Android 调用方公开 API | `:android` |
| 输出选择与原报告追溯 | `FactReport.output`, `api.fact`（`:engine`） |
| JSON文档、文件绑定与命令行 | `:cli` |

提供者负责解释输入字节并提供证据。报告组装会归并候选值并记录分歧。应用负责决定是否使用和保存结果。格式解析应放在相关提供者中，并通过资源准备共享容器处理逻辑。

直接提取会管理临时资源。显式准备资源的调用方负责其生命周期。[示例](../guides/prepared-resources_ZH.md)
展示了应在何处关闭这些资源。

## 更改应该放在哪里？

| 更改 | 负责方 | 依赖方向 |
|------------------------------------------|--------------------------------|--------------------------------------------------------|
| 查询、值或结果契约 | `:engine`, `api.fact` | 公共签名中不要包含平台类型。 |
| 来源声明和资源生命周期 | `:engine`, `api.resource` | 在各提供者之间共享准备流程。 |
| 格式解释 | `:engine` 中的相关提供者 | 读取已准备的视图并返回证据。 |
| Android 入口或打包 | `:android` | 依赖于 `:engine`。Android 类型保留在封装层。 |

## Code 接线（1.1.0）

`api.code` 定义不可变规则、目标、语义证明与见证选择。`api.code.dsl` 将 Kotlin 写法转换为同一棵规则树。
`api.fact` 负责按查询作用域匹配目标，并通过 `CodeRuleObservation` 将规则与支撑事实关联。
构造证据时检查种类和见证索引，组装报告时检查候选值、完整见证集合和来源关联。

```text
api.code.dsl -> api.code <- api.fact
```

图中只画直接依赖。`api.code` 仍通过 `api.resource` 间接依赖 `api.fact`。

`KernelExtractor` 只持规则配置，`KernelAnalyzer` 沿既有 prepare/borrow/账本执行。
`internal.provider.code` 拥有统一关系求值与每次调用的读字／lift 缓存，依赖中性 `internal.decoder.Aarch64Decoder`。
Code 输出进入既有 `ObservationBatch`、`FactGraph` 与 reconciliation；独立性仍由 `EvidenceIndependence` 判断。

`CodeRules.builtin()` 保留内置目录入口，当前返回空规则集。`samples/code-rules` 拥有 PRIO／PID／TGID 的 Java 与 JSON 示例，由调用者显式传入。这些 Android 5.10 ARM64 示例未经广泛验证，暂不纳入 builtin。规则模型和 DSL 测试对应各自的 API 包，提供者测试归 `internal.provider.code`，后端与打包测试归 `internal.decoder.sleigh`。共享测试数据仅在测试源码的 `testing` 包内。

```mermaid
flowchart LR
    Provider[internal.provider.code] --> SPI[internal.decoder]
    Adapter[decoder.sleigh] --> SPI
    Adapter --> Vendor[sleigh.vendor]
    Adapter --> Support[sleigh.support]
    Vendor --> Support
```

SLEIGH 正式适配器位于 `internal.decoder.sleigh`。`engine/src/sleigh/java` 保存已迁入 KSE 私有包的 Ghidra Java 源码，由普通 Java 任务直接编译；原已验证 SLA 和上游许可作为静态资源。Android 通过同版本 Maven 依赖复用 engine JAR；运行时不需要 native 库、NDK 或 ABI filter。每个 decoder 独占线程约束的 Java runtime，在释放输入 borrow 前关闭。旧下载、裁剪、重定位和 JNI 对照构建入口已退役，见[来源记录](../../engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md)及唯一计划 T2。
当前源码集成与验收结果见[唯一计划 T2](../plan/MASTER-PLAN.md)。
编写与验证入口见[规则指南](../guides/code-rules_ZH.md)。

`FactReport.output` 是默认关闭的纯输出投影；`OutputSelector` 复用同一独立性分组，只选择原正常候选。原report状态和可用性不变，冲突选择用独立`FactOutputState.CONFLICT_WITH_USABLE_VALUE`表示。CLI codec只用白名单公共record/accessor，不读取engine internal，也不重新投票；详见[CLI与输出指南](../guides/cli_ZH.md)。

## API 兼容性

1.0.0 基线覆盖文档支持的 Java 入口、不可变模型和 Kotlin DSL 公开使用方法，包括 `ScopedExpr` 与 builder。包含 `internal` 的包、`@InternalEngineApi`、`@hidden` 内部桥以及 Kotlin `internal` 生成入口均排除在外，即使 JVM 可见性允许访问。

1.x 保持源码／二进制兼容和已有语义。record 组件及构造器描述符、sealed 允许子类、enum 集合、公共构造接受范围和拒绝语义均属于合同。改变 record 形状，或增加会破坏调用者穷举分派的节点／枚举，需要新的 major；兼容重载、工厂和新目标规则可按 minor 推进。不能静默收紧构造限制，使原本合法的手写 AST 或 report 对象变为非法。

运行时搜索预算、后端细节和缓存是实现细节。预算耗尽必须保持具名不完整结果，不能伪成功。report 是进程内对象，不是持久化协议；不保证不同版本 proof 列表逐字节相同，但文档约定的语义和完整性保持稳定。序列化和来源一致性由调用者负责。

从 0.1.0 升级的变化见 [1.0.0 说明](../release-notes/1.0.0_ZH.md)。历史 0.x 版本之间不保证二进制兼容性。

1.1.0 的 JDK 输入迁移不兼容旧输入 API，逐项替换方式见 [1.1.0 迁移说明](../release-notes/1.1.0_ZH.md#兼容与迁移)。
