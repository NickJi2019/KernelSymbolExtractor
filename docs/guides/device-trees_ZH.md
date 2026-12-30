# 选择并扫描设备树

[English](device-trees.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

对于单个 DTB，请从[可运行的树查询](../tutorials/extraction_ZH.md#设备树)
和[节点计数器](../tutorials/extraction_ZH.md#流式扫描)开始。当输入包含多棵树或叠加层时，使用以下步骤。

## 列出可用的树

这里保留自 1.1.0 起弃用的 [`KernelResources.prepare`](prepared-resources_ZH.md)。调用者选择基础树和覆盖项，扫描结束后关闭相应资源。

单棵树使用 `KernelSource.rawFdt`，有序 DTB 列表使用
`vendorBoot`，叠加层条目使用 `dtbo`，文件支持的 ELF 加载段中的 FDT 使用
`elfWithDeviceTrees`。在下方提供一个 `ByteBuffer dtboSource`。代码片段展示了[资源准备成功后的处理方式](prepared-resources_ZH.md#资源由谁关闭)。

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.dtbo(dtboSource));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof FdtBlob blob) {
                System.out.println(blob.origin().sourceOffset() + " size=" + blob.size());
                blob.childIndex().ifPresent(index -> System.out.println("selector=" + index));
                blob.dtboEntry().ifPresent(entry -> System.out.println("DTBO id=" + entry.id()));
            }
        }
    }
}
```

DTBO 条目可能包含超出 FDT 自身大小的填充数据。它的位置无法确定哪个叠加层处于活动状态。

## 扫描选定的基础树

将 vendor boot 来源作为 `vendorBoot` 提供，将选定的子项索引作为
`int selectedIndex` 提供，并提供一个 `DeviceTreeRecordSink sink`。根据你的设备信息选择索引。不要假设第一个子项处于活动状态。

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.vendorBoot(vendorBoot));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        FdtBlob base = prepared.resources().stream()
                .filter(FdtBlob.class::isInstance).map(FdtBlob.class::cast)
                .filter(blob -> blob.childIndex().orElse(-1) == selectedIndex)
                .findFirst().orElse(null);
        if (base == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        var scan = KernelExtractors.scanDeviceTree(base, sink);
        if (!(scan instanceof ExtractionOutcome.Completed<?>)) {
            System.err.println(scan);
            return;
        }
    }
}
```

接收器收到的事件暂时不能作为最终结果。扫描完成后，先检查[扫描摘要](../tutorials/extraction_ZH.md#流式扫描)中的提供者终态和来源状态。失败或取消时，丢弃暂定输出。如有叠加层，请按应用顺序排列后调用
`KernelExtractors.scanDeviceTree(base, orderedOverlays, sink)`。在它返回前保持所有资源持有者处于打开状态。

## 改为读取一个属性

在同一个资源持有者的作用域内，将扫描替换为此查询。将选定的子项绑定到确切的 blob。缺少绑定会跳过整个视图。

```java
DeviceTreeChild child = DeviceTreeChild.index(KernelInput.vendorBoot(vendorBoot), selectedIndex);
FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(
    DeviceTreeView.base(child), "/chosen", "bootargs");
var analysis = KernelExtractors.analyzer().analyzePrepared(
    AnalysisRequest.of(property), List.of(), Map.of(), Map.of(child, base), List.of());
if (!(analysis instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)) {
    System.err.println(analysis);
    return;
}
var result = completed.report().result(property);
if (result.usable()) {
    byte[] bytes = result.candidates().get(0).value().bytes();
    System.out.println("bootargs length in bytes = " + bytes.length);
} else {
    System.err.println(result.state());
    result.diagnostics().forEach(System.err::println);
}
```

长度包含任何尾随 NUL。根据属性类型解码这些字节。此示例只打印长度，以避免记录启动参数。

如需按字节偏移选择 ELF，请参阅[固件区域](../reference/physical-layout_ZH.md)。
