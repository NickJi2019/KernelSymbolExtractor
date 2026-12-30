# 阅读报告

[English](reading-results.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

保留传给 `extract` 的查询。使用 `report.result(query)` 获取其带类型的结果。对每项查询分别检查 `usable()`。

## 什么时候可以直接取值

自 1.1.0 起，Code 规则允许在局部证据充分时提前结束。若应用还要求完整覆盖，请额外检查 `complete()`。

| `state()` | `complete()` | `usable()` | 如何处理 |
|---|---|---|---|
| `VALUE` | true | true | 可直接取值 |
| `VALUE` | false | true | 可采用局部推测，保留覆盖不足的信息 |
| `VALUE` | true | false | 检查候选是否满足策略 |
| `VALUE` | false | false | 查看证据、依赖和未覆盖原因 |
| `CONFLICT` | — | false | 保留分歧，查看支持事实 |
| `NO_CANDIDATE` | false | false | 检查未完成原因，不能推断不存在 |
| `NO_CANDIDATE` | true | false | 检查未命中原因，不能用零替代 |

`candidate.policySatisfied()` 只检查证据门槛。`result.usable()` 决定原始结果能否采用。`report.output(query).outputUsable()` 默认沿用原始判断。`report.output(query, true)` 另行评估[自动选值](cli_ZH.md)，可能在保留冲突时给出可用输出。

## 调用是否返回了报告？

| 入口                                  | 结果                                                    | 处理方式                                                                                                                           |
|---------------------------------------|---------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| 直接调用 `extract`                    | 参数验证期间出现 `ModelConstructionException`           | 修正请求，例如不要传入空的查询列表。                                                                                               |
| 直接调用 `extract`                    | `KernelExtractionCancelledException`                    | 停止操作。已被中断的线程也可能走到这条路径。                                                                                       |
| 直接调用 `extract`                    | `KernelExtractionException`                             | 检查阶段和失败详情。清理失败具有优先级，并且可能将较早发生的失败作为 suppressed exception 携带。                                   |
| [启动异步提取](async-extraction_ZH.md)（自 1.1.0 起） | `ModelConstructionException`、`KernelExtractionCancelledException` 或 `KernelExtractionException` | 尚未取得任务。分别检查参数、提交线程的中断状态或启动失败详情。 |
| `task.await()` | `InterruptedException` | 本次等待被中断。可再次等待，也可以显式取消任务。 |
| `task.await()` | `KernelExtractionCancelledException` 或 `KernelExtractionException` | 任务已结束，没有报告。区分取消与提取失败，检查异常的阶段和原因。 |
| `task.await()` 返回报告 | `SUCCEEDED` | 逐项检查 `report.result(query).usable()`。 |
| `analyzePrepared`                     | `Rejected`、`Failed` 或 `Cancelled`                    | 处理终止结果，不要读取报告。即使操作被取消，也要关闭你准备的资源。                                                                  |
| 直接返回或 analyzer `Completed`       | 报告可用                                                | 使用下表分别检查每个查询。                                                                                                         |

输入读取失败可能会出现在报告中。仅捕获异常会漏掉这些失败。反过来说，直接调用若抛出异常，则不会有报告。

## 为什么会得到 NO_CANDIDATE？

即使 `diagnostics()` 为空，也要检查 `complete()` 和 `attempts()`。请在仓库根目录运行以下两条命令。第一条故意将 DTB 传给启动镜像读取器。第二条会在有效的启动文件中查询不存在的名称。

```sh
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/board.dtb other missing'
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/boot.img other missing'
```

两份报告都包含两个 `NO_CANDIDATE` 结果。原因会告诉你下一步该怎么做。

| 输入和查询 | 是否完整 | 尝试及原因 | 操作 |
|---|---|---|---|
| DTB 作为启动文件，任一查询 | false | `NO_INPUT input.boot_corrupt` | 检查文件和输入工厂。 |
| 启动镜像，符号 `other` | false | `UNAVAILABLE symbol.no_table` | 提供匹配的符号映射表。 |
| 启动镜像，类型 `missing` | true | `MISS btf.not_found` | 检查此构建中的类型名称。 |
| System.map，不存在的名称 | true | `MISS symbol.not_found` | 检查拼写以及所选映射表。 |

如果无法打开文件，基于文件的示例会报告 `PREPARATION resource.open_failed` 并以错误退出。请检查解析后的路径和读取权限。在这种情况下没有可用的报告。

对于已返回的结果，像[首次查询](../tutorials/first-symbol_ZH.md#判断结果)一样读取 `attempt.state()` 和 `attempt.reason().value()`，无需额外的格式化辅助类。一个查询没有答案，不会使其他查询失效。

## 查询多个事实

此方法体假设 `btf` 是一个以 `ByteBuffer` 提供的 AArch64 小端 BTF 快照。按照[FirstSymbol](../tutorials/first-symbol_ZH.md) 中的方式导入 `KernelExtractors`、`FactQuery` 和 `KernelSource`，并导入 `io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget`。

```java
var size = FactQuery.typeSize("timespec64");
var layout = FactQuery.structLayout("timespec64");
var source = KernelSource.sysfsBtf(btf, BtfTarget.AARCH64_LE);
var report = KernelExtractors.extract(source, size, layout);

var answer = report.result(size);
if (answer.usable()) {
    var bytes = answer.candidates().get(0).value().value();
    System.out.println(bytes.toUnsignedString() + " bytes");
}
System.out.println(report.result(layout).state());
```

内核可能不包含此类型。请换成输入中存在的类型。要包含多个来源，请将 `java.util.List.of(first, second)` 作为 `extract` 的第一个参数传入。合并前请确认这些输入描述的是同一个内核。KSE 不会检查这一关系。

## 结果不可用时

| 观察结果                           | 解释                                                                                                                        |
|------------------------------------|-----------------------------------------------------------------------------------------------------------------------------|
| `usable()`                         | 一个值满足策略和证据要求；自 1.1.0 起，[合格局部 Code 支持](../reference/code-rules_ZH.md#evidence)可在覆盖不完整时可用。                                                                                        |
| `VALUE` 且 `usable() == false`     | 检查完整性和候选值的策略结果。                                                                                              |
| `CONFLICT`                         | 也要检查支撑事实。即使直接候选值为零个或一个，依赖项也可能冲突。顺序不代表值的优先级。                                        |
| `NO_CANDIDATE`                     | 检查[尝试原因](#为什么会得到-no_candidate)和完整性。不要用零代替。                                                           |
| `UNSUPPORTED`                      | 检查[来源与查询的配对](../reference/inputs_ZH.md)。                                                                             |
| `PARTIAL`                          | 常规候选值列表为空。请检查恢复出的观察结果和损坏详情。                                                                       |
| `complete() == false`              | 此查询或某个依赖项的覆盖不完整。请独立于状态检查这一点。                                                                     |
| `FAILED` 或 `INVALID`              | 重试前请查看报告诊断信息和输入。                                                                                             |

如果唯一结果未通过策略，请先查看[证据计数方式](../reference/evidence-and-verification_ZH.md)，再请求更多来源。

## 诊断结果

在程序逻辑中使用 `state()`、`usable()` 和结构化诊断代码。对象的打印文本只适合调试，可能随版本变化。

继续使用类型大小示例中的 `answer`。损坏的来源可以贡献恢复出的观察结果，同时其他来源也可能提供常规结果。报告可用值时，请将这些观察结果分开处理。

```java
System.out.println(answer.state() + " complete=" + answer.complete());
answer.attempts().forEach(System.out::println);
answer.diagnostics().forEach(System.out::println);
for (var recovered : answer.recoveredCandidates()) {
    System.out.println(recovered.value() + " damage=" + recovered.damage());
}
for (var dependency : answer.supportingFacts()) {
    var support = dependency.result();
    System.out.println(dependency.query() + " -> " + support.state());
    support.candidates().forEach(System.out::println);
    support.diagnostics().forEach(System.out::println);
}
for (var candidate : answer.candidates()) {
    System.out.println(candidate.value().value().toUnsignedString()
            + " bytes, evidence=" + candidate.evidenceLevel()
            + ", policy satisfied=" + candidate.policySatisfied());
}
```

同步调用已在返回前清理自己的资源；报告不可用不表示输入仍在使用。
异步任务和显式准备的释放时机见[输入生命周期表](../reference/inputs_ZH.md#何时可以修改或释放输入)。
