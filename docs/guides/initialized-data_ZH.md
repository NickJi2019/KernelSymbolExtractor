# 为读取初始化数据设置 Image 映射

[English](initialized-data.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

从[可运行的启动镜像和 System.map 示例](../tutorials/extraction_ZH.md#初始化数据)开始。
它读取 `sample_default.counter` 并打印 `90`。下面的变体使用一个必须同时包含 BTF 布局和符号表的 Image。

## 使用内嵌符号表的 Image

完整的 `inspectObject` 方法请参阅 [ImageQueries.java](../../samples/first-symbol/common/example/ImageQueries.java)。
在[持有 Image 的作用域](reuse-image_ZH.md)中，选择 `image` 后立即将类型查询替换为下面的代码块。对象查询不依赖示例中的 `timespec64` 查询。

传入 `UInt64 textImageOffset`，
表示解码后的 Image 中 `_text` 的字节位置。虚拟地址或压缩启动容器中的偏移量使用不同的坐标系。请根据独立已知的镜像布局信息获取该映射。

```java
var object = FactQuery.initializedObject("init_smoke", "smoke");
var objectLayout = FactQuery.structLayout("smoke");
var symbol = FactQuery.symbol("init_smoke", AddressSpace.TEXT_RELATIVE);
var request = AnalysisRequest.of(objectLayout, symbol, object);
var offsets = new java.util.IdentityHashMap<Arm64Image, UInt64>();
offsets.put(image, textImageOffset);
var outcome = KernelExtractors.analyzer().analyzePrepared(
    request, List.of(image), offsets, List.of());
if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
    var result = done.report().result(object);
    if (result.usable()) {
        var decoded = result.candidates().get(0).value();
        decoded.value().members().forEach(System.out::println);
    } else {
        System.err.println(result.state());
        result.supportingFacts().forEach(System.err::println);
    }
} else {
    System.err.println(outcome);
}
```

在映射和请求的资源列表中使用同一个 Image 实例。未映射的 Image 仍会提供 BTF 和符号信息，但会跳过静态数据分析。如果需要单独的 BTF 或符号视图，请将它们包含在该列表中，并保持其资源持有者处于打开状态。

使用前请[检查每项结果](reading-results_ZH.md)。缺失或冲突的依赖项可能导致对象没有可用值。

## 使用合成对象检查映射

[Java 消费方测试](../../samples/java-consumer/src/main/java/io/github/nickji2019/kernelsymbolextractor/sample/JavaConsumerSmoke.java)
运行 `verifyPreparedStaticDataFacade()`。它显式提供布局和符号报告，因此测试无需真实内核。

| 输入                                         | 测试值                                      |
|----------------------------------------------|---------------------------------------------|
| 解码后的 Image                               | 256 字节，其中字节 64 设为 `0x5a`           |
| `_text` 的位置                               | 字节 0                                      |
| `init_smoke` 相对于 `_text` 的位置           | 64 字节                                     |
| `smoke` 的布局                               | 一个位于偏移量 0、名为 `value` 的无符号字节 |

该成员位于字节 0 + 64 + 0。测试会检查解码后的整数是否为 90。其预计算依赖项会直接传入 `extractStaticData`。
上面的 analyzer 示例则需要包含符号和类型的来源。单独一个 256 字节的测试 Image 无法提供这两种依赖项。
