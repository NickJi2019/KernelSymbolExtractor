# 何时自行准备资源

[English](prepared-resources.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

对于一次符号或 BTF 查询，请使用
[直接提取](../tutorials/extraction_ZH.md#启动镜像)。它会自动关闭用过的视图。

1.1.0 只弃用 `KernelResources.prepare(KernelSource)`。对于高层支持的事实查询，将来源和查询直接交给 `KernelExtractors.extract`，并保留已配置的规则和选项。

需要列出全部资源、选择子项、读取指定范围或跨调用复用视图时，仍可使用 `prepare`。这些用法继续受支持，暂无移除计划。最后一个借用方结束后，由调用者关闭 `Ready` 返回的资源。

| 你需要做什么？                                  | 指南                                               |
|--------------------------------------------------|----------------------------------------------------|
| 对同一个启动镜像执行两次查询                    | [复用 Image](reuse-image_ZH.md)                       |
| 在已准备的 Image 上运行规则 | [配置提取器并读取报告](code-provider_ZH.md) |
| 检查原始 BTF 表、符号文本或 ELF 段              | [检查元数据](inspect-metadata_ZH.md)                  |
| 列出设备树、选择基础树或应用叠加层             | [选择并扫描设备树](device-trees_ZH.md)                |
| 使用已知映射读取初始化数据                    | [映射 Image](initialized-data_ZH.md)                  |

使用异步提取时（自 1.1.0 起），库仍管理准备过程。请把输入保留到[任务结束](async-extraction_ZH.md#何时释放输入资源)。

## 资源由谁关闭？

1. 将[使用期间内容稳定的输入](../reference/inputs_ZH.md#何时可以修改或释放输入)
   传给 `KernelResources.prepare`。准备过程会阻塞调用线程。
2. 在访问资源前处理 `Rejected`、`Failed` 或 `Cancelled`。
   只有 `Ready` 会提供资源持有者。请使用 try-with-resources 打开它。
3. 检查 `resources()` 和 `attempts()`。就绪的资源持有者可能没有匹配的
   视图。按类型选择。若有多个子项，则按预期坐标选择。
4. 在最后一次读取或分析器调用结束前，保持每个资源持有者处于打开状态。
   分析器借用视图，但不会负责关闭其资源持有者。
5. 将[分析结果](reading-results_ZH.md#调用是否返回了报告)
   与准备结果分开检查。关闭资源持有者后，不要再使用其视图。

指南展示的是 Java 方法体。进行范围读取时，请使用可传播
`IOException` 的方法。在 Android 上，请在 UI 线程之外调用这些方法。
在 Android 上可使用 `AndroidKernelExtractors.analyzer()`。
