# 未发布说明

保留高层同步提取，新增 `extractAsync`、`ExtractionTask`、不可变进度快照与 `ExtractionOptions`，支持后台执行和独立来源有界并行。见[用法与生命周期](../guides/async-extraction_ZH.md)。

兼容性：默认情况下 source 方法可能在库 worker 上执行；同步调用显式设置 `maxParallelSources=1` 可保留调用线程执行。进度以步骤计数，输入支持资源须保留到任务终态。显式 prepared／外部 provider API 保留原合同。并行 fail-fast 可能观测到与串行不同的故障子集。

下一发布版本尚未分配；已发布的 1.0.0 不含本功能。坐标、报告／输出合同与 caller-owned 序列化保持不变，不覆盖重发 1.0.0。
