# Kernel Symbol Extractor 文档

[English](README.md) · **简体中文**

[项目首页](../README_ZH.md) · [快速入门](#快速入门) · [按输入查找](#按手头的文件查找示例) · [CLI](guides/cli_ZH.md) · [API 参考](reference/api_ZH.md) · [路线图](ROADMAP_ZH.md)

## 快速入门

**命令行** · [下载 JVM 或 Android CLI 并读取 JSON 报告](guides/cli_ZH.md)。示例无需真实内核镜像。

**Java 与 Kotlin**

1. [安装 JVM 或 Android 依赖](guides/installation_ZH.md)。
2. [直接调用一次符号查询](tutorials/first-symbol_ZH.md)，或[在 Android 中显示结果](tutorials/android_ZH.md)。
3. [判断结果是否可用，再读取候选值](guides/reading-results_ZH.md)。
4. [按调用方式确认何时可以释放输入](reference/inputs_ZH.md#何时可以修改或释放输入)。

完成首次接入后，再查看[六种能力示例](tutorials/extraction_ZH.md)或[第一条 Code 规则](tutorials/first-code-rule_ZH.md)。

自 1.1.0 起，还可以[在后台提取并显示进度](guides/async-extraction_ZH.md)。
版本变化见 [1.1.0 说明](release-notes/1.1.0_ZH.md)。

## 按手头的文件查找示例

| 输入 | 查询与示例 | 进一步了解 |
|---|---|---|
| `System.map` | [查询符号](tutorials/extraction_ZH.md#符号) | [地址空间](reference/inputs_ZH.md#符号文本) |
| 原始 BTF | [查看类型和枚举](tutorials/extraction_ZH.md#btf-类型) | [预览表头](guides/inspect-metadata_ZH.md#检查独立-btf-表的表头) |
| `boot.img` | [同时查询符号和类型](tutorials/extraction_ZH.md#启动镜像) | [复用已准备的 Image](guides/reuse-image_ZH.md) |
| ARM64 Image 或含该镜像的 `boot.img` | [用 Code 判断函数是否返回指定常量](tutorials/extraction_ZH.md#code) | [用 Java 或 Kotlin 编写规则](guides/code-rules_ZH.md) |
| 启动镜像和符号表 | [读取对象的整数成员](tutorials/extraction_ZH.md#初始化数据) | [Image 地址映射](guides/initialized-data_ZH.md) |
| DTB | [读取属性和内存范围](tutorials/extraction_ZH.md#设备树) | [容器与叠加层](guides/device-trees_ZH.md) |
| 含固件内存映射表的 DTB | [按名称读取内存区域](tutorials/extraction_ZH.md#物理布局) | [证据能说明什么](reference/physical-layout_ZH.md#证据边界) |

还可以[在扫描时逐条处理记录](tutorials/extraction_ZH.md#流式扫描)，
或[了解来源、提供者和报告之间的关系](explanation/extraction-model_ZH.md)。

对于其他输入，请[查看支持的格式](reference/inputs_ZH.md)、[检查元数据](guides/inspect-metadata_ZH.md)
或[准备和复用资源](guides/prepared-resources_ZH.md)。

## 查阅接口和使用条件

- [API 入口](reference/api_ZH.md)列出每项工作对应的类和 API 文档。
- [输入格式](reference/inputs_ZH.md)说明支持的来源、压缩方式和格式限制。
- [证据与验证](reference/evidence-and-verification_ZH.md)解释多份结果一致的含义以及证据等级。
- [物理布局](reference/physical-layout_ZH.md)说明如何查询内存区域，以及固件声明能证明什么。
- [CLI 与输出选择](guides/cli_ZH.md)介绍结构化请求与 JSON 报告。
- [Android 兼容性](tutorials/android_ZH.md#android-兼容性)列出编译 SDK、Java API 和示例的最低平台要求。
- [版本说明](release-notes/1.1.0_ZH.md)记录发布范围和兼容性变化。

- [Code 规则合同（1.1.0）](reference/code-rules_ZH.md)：AST、捕获、原子和内存域；[兼容变化](release-notes/1.1.0_ZH.md)。

## 参与 KSE 开发

维护者可以从[贡献指南](../CONTRIBUTING_ZH.md)了解构建、测试、模块边界、发布流程和工程规范。
指南也提供内部计划与历史研究的入口。使用 KSE 时可以跳过这些内容。
