# 未发布的变化

[English](unreleased.md) · **简体中文** · [文档首页](../README_ZH.md)

以下变化在 [1.0.0](1.0.0_ZH.md) 之后加入，下一版本号尚未确定。

## 异步提取与进度

`KernelExtractors` 和配置了规则的 `KernelExtractor` 新增 `extractAsync`。
可以[显示进度、取消任务并在后台读取报告](../guides/async-extraction_ZH.md)。
现有同步 `extract` 仍会等待提取结束。报告格式和序列化职责保持不变。

## 升级时检查输入来源

- 同步和异步提取默认并行处理独立来源。来源方法可能在工作线程执行。
  若依赖调用线程的 `ThreadLocal`，请在同步调用时[将并行度设为 1](../guides/async-extraction_ZH.md#限制并行来源数)。异步调用设为 1 时仍在后台运行。
- 并行执行遇到致命错误时会停止剩余工作。此时观察到的错误可能与串行执行时不同。
  清理失败仍优先于提取失败。
- `analyzePrepared`、外部提供者调用和流式扫描仍为阻塞调用。
