# 异步提取与进度

[English](async-extraction.md) · **简体中文** · [API 入口](../reference/api_ZH.md)

本指南对应当前源码的新 API，尚未发布到 Maven。已有同步 `extract` 继续可用；高层同步和异步入口都自动并行处理独立来源。显式 `analyzePrepared`、外部 provider 与流式扫描保留原有阻塞合同。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;

// sources、query 沿用现有 KernelSource 与 FactQuery；配置规则的 extractor 用法相同。
ExtractionTask task = KernelExtractors.extractAsync(sources, new ExtractionOptions(2), query);

// UI 的既有刷新回调中读取；不触发 I/O，也不推进任务。
ExtractionProgress p = task.progress();
if (p.totalUnits().isPresent()) {
    double fraction = (double) p.completedUnits() / p.totalUnits().getAsLong();
    // 将 fraction 和 p.stage() 显示到 UI。
} else {
    // 总步骤数尚未确定，显示准备阶段及不确定进度。
}

// 用户点击取消时只调用 task.cancel()。
// 以下等待／关闭放在 caller 的后台执行路径，不放 UI 回调：
try (task) {
    var report = task.await();
    // 仍要检查 report.result(query) 的状态、候选和可用性。
}
```

不传 options 时，并行上限取 CPU 数与 4 的较小值。`maxParallelSources` 接受 1..32，仅限制一个任务；多个同时运行的任务由调用者限制数量。同步调用设为 1 时，所有步骤在原调用线程执行。默认并行会改变 source 方法的执行线程，不能依赖 UI 线程或 caller ThreadLocal。

进度是步骤计数，不是耗时估计。准备阶段可从 `sources()` 展示已准备来源数；计划确定后，`totalUnits` 固定，完成数单调增加，包括准备、provider 步骤、归并和清理。单个长步骤内部不提供连续百分比，可同时显示活动来源和不确定动画。读取可跳过中间 revision；快照不是事件日志。来源 `FINISHED` 只说明分析步骤结束，任务进入终态才说明其内部资源已清理。`SUCCEEDED` 表示产生报告，不表示所有查询都获得可用事实。

`cancel()` 非阻塞，返回 true 只表示首次接受取消请求。`await()` 等到清理完成后返回同一报告，或抛现有具名提取／取消异常；等待线程被中断会抛 `InterruptedException`，不会自动取消任务。`close()` 请求取消并等待收束，中途被中断仍完成清理，再恢复中断标志；只重新抛清理失败。任务正常结束会自动清理，无需依赖 GC 或 close 才释放内部 lease。

调用者必须让 source 的支持资源可用到任务终态。异步提交只复制来源列表和查询数组，不读取输入；字节版本在后台 `openRead()` 时固定。需要提交时快照的调用者应先准备稳定 source。库只关闭自己获取的 lease，不关闭调用者持有的 PFD／source 容器。同一 `KernelSource` 对象重复传入只准备一次；不同描述符引用同一 `ArtifactSource` 时在任务内串行访问。多个不同 source 对象若共享非线程安全状态，需自行隔离或将并行度设为 1；同一个 source 被多个任务使用时也由调用者协调。

独立来源可以并行，依赖证据的阶段会等待所需结果；最终报告按原输入／provider 顺序入账，完整保留候选与冲突。并行硬失败会停止剩余工作，已观测失败子集可能不同于串行首错；清理失败仍优先于普通提取失败。源必须遵守既有有界 I/O 与中断合同，库不会强制杀死永久阻塞线程或提前宣称取消完成。
