# 在提取时显示进度

[English](async-extraction.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

本指南使用[尚未发布的 API](../release-notes/unreleased_ZH.md)。1.0.0 不包含这些接口。

用 `extractAsync` 启动提取，将返回的 `ExtractionTask` 交给界面和后台线程。
界面读取进度或请求取消，后台线程等待报告。

## 同时查询两份符号表

下面的 Java 17 示例查询[首次查询](../tutorials/first-symbol_ZH.md)中的 `example_start`。
`map` 是 System.map，`symbols` 是已保存的 kallsyms 文本。两份输入都使用静态虚拟地址。
请确认它们来自同一内核构建。声明[地址空间](../reference/inputs_ZH.md#符号文本)不会转换运行时地址。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionOptions;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionTask;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

class AsyncLookup {
    private static final FactQuery.SymbolLookup QUERY =
            FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);

    static ExtractionTask start(ArtifactSource map, ArtifactSource symbols) {
        var sources = List.of(
                KernelSource.systemMap(map),
                KernelSource.kallsymsText(symbols, AddressSpace.STATIC_VIRTUAL));
        return KernelExtractors.extractAsync(sources, new ExtractionOptions(2), QUERY);
    }

    static String result(ExtractionTask task) throws InterruptedException {
        try (task) {
            var result = task.await().result(QUERY);
            if (!result.usable()) {
                return result.state().toString();
            }
            long bits = result.candidates().get(0).value().value().toBits();
            return "0x" + Long.toUnsignedString(bits, 16);
        }
    }
}
```

调用 `var task = AsyncLookup.start(map, symbols);` 后即可返回界面。
提交时库会复制来源列表和查询数组。后台打开每个来源的 `openRead()` 时才固定该次读取的字节。
若要保留提交时的内容，请提前创建[不可变快照](../../samples/first-symbol/common/example/FirstSymbol.java)。

## 刷新进度条

在现有的界面刷新回调中读取一次快照。下面用控制台输出演示进度条的两种显示方式。

```java
var progress = task.progress();
var total = progress.totalUnits();
if (total.isPresent()) {
    double fraction = (double) progress.completedUnits() / total.getAsLong();
    System.out.printf("%s %.0f%%%n", progress.stage(), fraction * 100);
} else {
    System.out.println(progress.stage());
}
```

| 何时 | 界面如何显示 |
|---|---|
| 准备输入，尚无总步数 | 显示当前阶段和不确定进度条。可用 `sources()` 列出每个来源的 `kind()` 和 `state()`。 |
| 总步数已确定 | 用 `fraction` 设置进度条。总步数固定，包含准备、分析、归并和清理。单个步骤耗时较长时，百分比可能停留一段时间。 |
| `state()` 离开 `RUNNING` | 停止刷新。根据后台返回的报告或异常显示结果。 |

读取快照不会触发输入读取或推动任务执行。两次刷新之间可能跳过多个 `revision()`。
若要把进度对应到文件名，用 `inputIndex()` 查找该来源在原列表中首次出现的位置，索引从 0 开始。

## 等待结果或取消

在后台调用 `AsyncLookup.result(task)`。对于示例中地址一致的两份符号表，预期结果为 `0x1020`。
`SUCCEEDED` 表示已生成报告。每项查询仍需检查 `usable()`，再[读取候选值或诊断冲突](reading-results_ZH.md)。

- 用户点击取消时，调用 `task.cancel()`。返回 `true` 表示首次接受请求，清理可能仍在进行。
- `await()` 在清理后返回报告，或抛出 `KernelExtractionCancelledException` 或 `KernelExtractionException`。
  中断等待线程会抛出 `InterruptedException`，任务本身继续运行。本例退出 `try` 时还会调用 `close()`，请求取消仍在运行的任务并等待清理。
- 任务结束时库会自动关闭自己打开的读取资源。请将自己持有的文件描述符保留到**整个任务结束**。
  单个来源显示 `FINISHED` 时，其他步骤可能仍需使用它。请勿在界面线程或来源回调里等待或关闭任务。

## 限制并行来源数

`extract` 和 `extractAsync` 默认并行处理独立来源，上限取可用处理器数和 4 中的较小值。
`ExtractionOptions` 接受 1 到 32，只限制本次任务。若同步调用必须在原线程读取输入，
请用 `KernelExtractors.extract(sources, new ExtractionOptions(1), query)`。

同一个 `KernelSource` 对象只准备一次。同一任务中，多个来源共用一个 `ArtifactSource` 时，库会串行访问它。
若不同对象共用非线程安全的状态，请隔离这些状态或将并行度设为 1。跨任务共享输入时，请自行协调访问。
