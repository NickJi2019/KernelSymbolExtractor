# 在后台提取并显示进度

[English](async-extraction.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

本指南使用[尚未发布的接口](../release-notes/unreleased_ZH.md)。1.0.0 不包含这些接口。

## 将同步调用改为异步调用

沿用[首次查询](../tutorials/first-symbol_ZH.md)中的查询。这里的 `source` 是用 `KernelSource.systemMap(map)` 创建的 `KernelSource`，其中 `map` 是输入快照。将
`var report = KernelExtractors.extract(source, query);` 换成下面这行。

```java
var task = KernelExtractors.extractAsync(source, query);
```

保留这个任务。在界面刷新时读取进度。

```java
var progress = task.progress();
```

在后台线程等待报告。这里可能抛出 `InterruptedException`。

```java
var report = task.await();
```

如果只想让多个来源并行处理，可以继续用同步 `extract`。两种入口都[自动安排独立来源](#同时处理多个来源)。

## 在界面上显示进度

每次刷新只调用一次 `progress()`，用同一份快照更新进度条和文字。读取快照不会触发输入读取。
任务可能在第一次刷新前就结束，也可能在总步数确定前失败。先看 `state()`，再决定是否显示百分比。

下面的 Java 17 方法使用 `io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionProgress`。

```java
static String status(ExtractionProgress p) {
    return switch (p.state()) {
        case SUCCEEDED -> "100%";
        case REJECTED -> "Rejected";
        case FAILED -> "Failed";
        case CANCELLED -> "Cancelled";
        case RUNNING -> {
            if (p.cancellationRequested()) yield "Cancelling";
            if (p.totalUnits().isEmpty()) yield p.stage().name();
            double ratio = (double) p.completedUnits() / p.totalUnits().getAsLong();
            yield p.stage() + " " + Math.min(99, (int) (100 * ratio)) + "%";
        }
    };
}
```

- **准备输入时**，总步数未知，显示不确定进度条和当前阶段。计划确定后，总步数固定，包含准备、分析、归并和清理。每步耗时不同，百分比不能预测剩余时间。
- **查看各来源时**，遍历 `progress.sources()`。用 `inputIndex()` 从原列表找出文件名（从 0 开始），用 `state()` 显示该来源的状态。`completedSteps()` 和 `totalSteps()` 只计该来源的分析步骤，不能相加得到整体进度。
- **结束时**，只要状态离开 `RUNNING` 就停止刷新。任务运行中最多显示 99%，即使完成了 201 步中的 200 步。只有成功才显示 100%。

参见[在 Android 界面中显示进度](../tutorials/android_ZH.md#在界面中显示进度)。

## 等待并读取报告

在后台调用 `await()`，处理或声明 `InterruptedException`。成功后用原来的 `report.result(query).usable()` 检查每项查询。
`SUCCEEDED` 只说明生成了报告。启动失败、等待被中断和没有可用候选值的处理方式见[阅读报告](reading-results_ZH.md#调用是否返回了报告)。

## 取消正在运行的任务

取消按钮调用 `task.cancel()`，无需等待。首次接受请求时返回 `true`。
这时可禁用按钮并显示“正在取消”。清理仍可能失败，请以最终状态为准。

中断等待线程只会结束该次等待。若页面离开时也要停止提取，请主动调用 `cancel()`。
切换任务时，更新界面前核对任务仍是当前任务，避免旧结果覆盖新结果。

## 同时处理多个来源

在后台运行以下方法体。用[首次查询的快照方法](../../samples/first-symbol/common/example/FirstSymbol.java)
将 [System.map](../../samples/first-symbol/shared/System.map) 和 [types.btf](../../samples/first-symbol/shared/types.btf)
读成 `ArtifactSource map` 和 `ArtifactSource btf`。沿用首次查询的导入，另导入
`java.util.List` 和 `io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget`。
方法需处理或声明 `InterruptedException`。

```java
var sources = List.of(KernelSource.systemMap(map),
        KernelSource.sysfsBtf(btf, BtfTarget.AARCH64_LE));
var symbol = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var size = FactQuery.typeSize("sample");
var task = KernelExtractors.extractAsync(sources, symbol, size);
var report = task.await();
var address = report.result(symbol);
var bytes = report.result(size);
if (address.usable() && bytes.usable()) {
    long bits = address.candidates().get(0).value().value().toBits();
    System.out.println("0x" + Long.toUnsignedString(bits, 16));
    System.out.println(bytes.candidates().get(0).value().value().toUnsignedString());
}
```

预期输出为两行，分别是 `0x1020` 和 `8`。换用自己的输入时，请确认它们来自同一内核构建。
若需要直接等待结果，把启动与等待两行合并为 `var report = KernelExtractors.extract(sources, symbol, size);`。

[可运行的 Java 测试](../../samples/java-consumer/src/test/java/io/github/nickji2019/kernelsymbolextractor/sample/AsyncExtractionTest.java)
用两个独立来源检查并行读取、进度、资源关闭及同步结果。按[本地构建说明](../../CONTRIBUTING_ZH.md)准备环境，确保 Gradle 能找到 JDK 17 工具链。
在仓库根目录运行以下命令。版本号仅用于本地验证。

```sh
version=1.1.0-async-docs.1
./gradlew :engine:publishAllPublicationsToConsumerRepository -PVERSION_NAME="$version"
./gradlew -p samples/java-consumer -PkseVersion="$version" \
    -PstagedRepository="$PWD/build/consumer-repository" test --tests '*AsyncExtractionTest'
```

## 限制并行来源数

默认上限取可用处理器数和 4 中的较小值。只有需要调整时才传入
`api.execution.ExtractionOptions`，范围为 1 到 32，每个任务分别生效。

| 需要 | 调用方式 |
|---|---|
| 在原调用线程上依次处理 | `KernelExtractors.extract(sources, new ExtractionOptions(1), query)` |
| 在后台依次处理 | `KernelExtractors.extractAsync(sources, new ExtractionOptions(1), query)` |

同一个 `KernelSource` 对象只准备一次。同一任务中，多个来源共用一个 `ArtifactSource` 时，库会串行访问它。
若不同对象共用非线程安全的状态，请隔离这些状态或将并行度设为 1。跨任务共享输入时，请自行协调访问。

## 何时释放输入资源

提交时只复制来源列表和查询数组。每次读取的内容在后台调用 `openRead()` 时固定。
需要保留提交时的内容时，请先创建快照。

任务自动清理自己取得的资源。请保留自己持有的文件描述符，直到**整个任务结束**。
单个来源进入 `FINISHED` 后，其他步骤仍可能使用它。

如果必须提前退出并确认清理结束，可在后台调用 `task.close()`。它会请求取消仍在运行的任务，并等待清理。
在 `try (task)` 中注册界面回调后就返回，会立即触发关闭。请勿在界面线程或来源回调中调用 `await()` 或 `close()`。
