# 对同一个启动镜像执行两次查询

[English](reuse-image.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

对于单次调用，请使用[直接查询启动镜像的示例](../tutorials/extraction_ZH.md#启动镜像)。

这里保留自 1.1.0 起弃用的 [`KernelResources.prepare`](prepared-resources_ZH.md)。两次请求借用同一个选定的 Image。第二次请求完成或提前退出时关闭资源。

如果要根据第一次查询的结果决定下一步查什么，可以复用同一份 Image。
对于已知的批量查询，请使用[一次直接查询](reading-results_ZH.md#查询多个事实)。

导入语句和完整的 `inspectType` 方法请参见
[ImageQueries.java](../../samples/first-symbol/common/example/ImageQueries.java)。

为包含 BTF 的 boot v3/v4 镜像提供稳定的 `ByteBuffer source`。
第一次查询会检查某个类型的大小。只有检查成功后，第二次查询才会获取其布局。
准备过程会处理原始、gzip 和 legacy LZ4 Image 负载。对于独立的 Image，
请改用 `KernelSource.arm64Image(source)`。

```java
var preparation = KernelResources.prepare(KernelSource.androidBoot(source));
if (!(preparation instanceof PreparationOutcome.Ready ready)) {
    System.err.println(preparation);
    return;
}
try (var owner = ready.resources()) {
    var images = owner.resources().stream()
            .filter(Arm64Image.class::isInstance)
            .map(Arm64Image.class::cast)
            .collect(java.util.stream.Collectors.toList());
    if (images.size() != 1) {
        System.err.println(owner.attempts());
        return;
    }
    var image = images.get(0);
    var analyzer = KernelExtractors.analyzer();
    var size = FactQuery.typeSize("timespec64");
    var first = analyzer.analyzePrepared(AnalysisRequest.of(size), List.of(image));
    if (!(first instanceof ExtractionOutcome.Completed<CombinedFactReport> initial)) {
        System.err.println(first);
        return;
    }
    var answer = initial.report().result(size);
    if (!answer.usable()) {
        System.err.println(answer.state());
        return;
    }
    System.out.println(answer.candidates().get(0).value().value().toUnsignedString());
    var layout = FactQuery.structLayout("timespec64");
    var second = analyzer.analyzePrepared(AnalysisRequest.of(layout), List.of(image));
    if (second instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
        var details = done.report().result(layout);
        if (details.usable()) {
            System.out.println(details.candidates().get(0).value());
        } else {
            System.err.println(details.state());
        }
    } else {
        System.err.println(second);
    }
}
```

两次调用都会借用同一份已准备的字节。每次调用都会生成自己的
[报告](reading-results_ZH.md)。复用并不意味着查询结果会被缓存。
对于初始化数据，还需[提供 Image 映射](initialized-data_ZH.md)。
