# API 入口

[English](api.md) · **简体中文**

[文档首页](../README_ZH.md) · [可运行示例](../tutorials/extraction_ZH.md)

从[查询一个符号](../tutorials/first-symbol_ZH.md)开始。使用此索引查找负责每个步骤的类。

| 职责 | 公共入口 | 使用指南 |
|---|---|---|
| 由库管理准备过程并提取事实 | `KernelExtractors` | [首次查询](../tutorials/first-symbol_ZH.md) |
| 异步提取、读取进度和取消（自 1.1.0 起） | `KernelExtractors.extractAsync`, `KernelExtractor.extractAsync`, `ExtractionTask`, `ExtractionProgress` | [显示进度](../guides/async-extraction_ZH.md) |
| 声明输入类型并提供稳定字节 | `KernelSource`, JDK `Path` / `ByteBuffer` | [输入](inputs_ZH.md) |
| 为提取器配置规则集 | `KernelExtractors.withCodeRules`, `KernelExtractor` | [使用 Code](../guides/code-provider_ZH.md) |
| 声明规则并匹配目标 | `CodeRules`, `CodeTarget`, `FactQuery.matchesCodeTarget` | [Java 工厂与 Kotlin DSL](../guides/code-rules_ZH.md) |
| 规则值、条件、捕获和内存前提 | `CodeExpression`, `CodeCondition`, `CodeCapture`, `CodeMemorySpan`, `CodeMemoryAccess`, `CodePrivateRegion` | [规则合同（1.1.0）](code-rules_ZH.md) |
| 发起带类型的查询并检查候选值 | `FactQuery`, `FactReport` | [读取结果](../guides/reading-results_ZH.md) |
| 追溯规则执行过程和候选证据 | `CodeRuleObservation`, `CodeSemanticProof`, `CodeWitnessSelection` | [读取报告](../guides/code-provider_ZH.md#read) |
| 查看原始结果或按需选择输出 | `FactReport.result`, `FactReport.output`, `FactOutput` | [输出选择与 CLI](../guides/cli_ZH.md) |
| 枚举资源或复用选定视图 | `KernelResources.prepare`（自 1.1.0 起弃用，仍受支持） | [准备](../guides/prepared-resources_ZH.md) |
| 扫描符号、BTF 观测结果或选定的树 | `KernelExtractors.scanSymbols`, `scan`, `scanDeviceTree` | [流式处理示例](../tutorials/extraction_ZH.md#流式扫描) |
| 在 Android 上分析已准备的输入或扫描树 | `AndroidKernelExtractors.analyzer`, `scanDeviceTree` | [Android 教程](../tutorials/android_ZH.md#应该调用哪个-api) |
| 实现提供者 | `KernelEvidenceProvider` | [模块职责](../development/module-boundaries_ZH.md) |

## 阅读 API 文档

下载 1.1.0 版 Javadoc：[核心库](https://repo.maven.apache.org/maven2/io/github/nickji2019/kernel-symbol-extractor/1.1.0/kernel-symbol-extractor-1.1.0-javadoc.jar)
或 [Android 封装](https://repo.maven.apache.org/maven2/io/github/nickji2019/kernel-symbol-extractor-android/1.1.0/kernel-symbol-extractor-android-1.1.0-javadoc.jar)。
将归档附加到 IDE，或解压后打开 `index.html`。
使用与你的依赖版本相匹配的文档。

也可以从对应版本的源码生成 Javadoc。

```sh
./gradlew :engine:javadoc :android:javaDocReleaseJar
```

核心库 HTML 文档入口为 `engine/build/docs/javadoc/index.html`。Android 的
Javadoc JAR 生成在 `android/build/` 下。
构建前请参阅[贡献者准备事项](../../CONTRIBUTING_ZH.md)。

在生成的文档附加到项目之前，当前源码提供准确的签名和契约：

- [KernelExtractors](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelExtractors.java)
- [KernelExtractor](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelExtractor.java)
- [ExtractionState](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionState.java)
- [ExtractionStage](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionStage.java)
- [SourceProgress](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/SourceProgress.java)
- [SourceExecutionState](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/SourceExecutionState.java)
- [ExtractionTask](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionTask.java)
- [ExtractionProgress](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionProgress.java)
- [ExtractionOptions](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionOptions.java)
- [KernelResources](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelResources.java)
- [KernelScan](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelScan.java)
- [FactQuery](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/fact/FactQuery.java)
- [FactReport](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/fact/FactReport.java)
- [KernelSource](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/resource/KernelSource.java)
- [KernelEvidenceProvider](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/provider/KernelEvidenceProvider.java)
- [AndroidKernelExtractors](../../android/src/main/java/io/github/nickji2019/kernelsymbolextractor/android/AndroidKernelExtractors.java)

包含 `internal` 的包属于实现细节，即使其中的类对 Java 可见也是如此。请参阅[API 兼容性](../development/module-boundaries_ZH.md#api-兼容性)。
