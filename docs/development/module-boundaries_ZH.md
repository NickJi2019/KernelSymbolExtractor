# 模块边界

[English](module-boundaries.md) · **简体中文**

此仓库包含两个 Gradle 模块。`:engine` 包含 Java API 和
Kotlin/JVM 实现。`:android` 提供面向 Android 的入口，并依赖于
`:engine`。

```mermaid
flowchart TD
    Android[Android application] --> Facade[Android facade]
    Facade --> Engine[Engine]
    JVM[Java or Kotlin/JVM application] --> Engine
    Engine --> Prepare[Prepare source views]
    Prepare --> Providers[Read metadata]
    Providers --> Report[Typed report]
```

| 职责 | 入口或模块 |
|-----------------------------------------|----------------------------------------------------|
| 选择来源并获取有界视图 | `api.resource`, `KernelResources`（`:engine`） |
| 描述问题并检查答案 | `api.fact`, `FactQuery`, `FactReport`（`:engine`） |
| 执行或组合请求 | `KernelExtractors`（`:engine`） |
| 增量读取选定输入 | `KernelScan`（`:engine`） |
| 实现提供者 | `api.provider`（`:engine`） |
| 向 Android 调用方公开 API | `:android` |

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

## 当前分支的 Code 接线（未发布）

`api.code` 是规则与证据的不可变 Java owner；`api.code.dsl` 只负责 Kotlin 编写作用域并冻结为同一 AST。
`KernelExtractor` 只持规则配置，`KernelAnalyzer` 沿既有 prepare/borrow/账本执行。
`internal.provider.code` 拥有统一关系求值与每次调用的读字／lift 缓存，依赖中性 `internal.bridge.Aarch64Decoder`。
Code 输出进入既有 `ObservationBatch`、`FactGraph` 与 reconciliation；独立性仍由 `EvidenceIndependence` 判断。

SLEIGH 正式适配器位于 `engine/internal/sleigh`，JNI 位于 `engine/src/main/cpp`；`engine/sleigh.gradle.kts` 统一固定来源、SLA、host native 和 service 打包。Android AAR 从同一 JNI 构建 arm64-v8a native，复用 engine service；没有新 Gradle module 或第二适配器。`sleighTest` 只装饰正式实现注入故障。native context 在资源 borrow 释放前关闭，VM library 由 classloader 拥有。
完整调用链图及后续平台边界维护在[唯一 Code 设计](../plan/code-provider-design.md#m4-正式后端装载与平台打包)，
编写与验证入口见[规则指南](../guides/code-rules_ZH.md)。

## API 兼容性

对于 `0.x` 版本，请使用文档说明的公共入口，并在升级时重新编译。即使 Java 可见性允许访问，也应将包含 `internal` 的包视为实现细节。不同 `0.x` 版本之间不保证二进制兼容性。
