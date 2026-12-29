# PhysicalLayout API 参考

[English](physical-layout.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

请先使用随附的 DTB 运行[完整的物理区域示例](../tutorials/extraction_ZH.md#物理布局)，
再调整以下 ELF 选择方式。

## 范围

`FactQuery.physicalRegion(view, label)`、
`FactQuery.kernelPhysicalLoad(view)` 和
`FactQuery.kernelPhysicalOffset(view)` 是彼此独立的 `KernelImage` 查询。每个查询
都要求调用方选择一个 `DeviceTreeView`，且该视图的根节点必须在同一次阻塞式分析调用中可用。对于包含 FDT 跨度的 ELF，请通过显式的
`DeviceTreeChild.elfOffset(input, offset, totalSize)` 选择来创建视图。
该库不会根据文件名或分区标识来选择 ELF 子项、vendor_boot 子项或叠加层顺序。

## 区域结果

当前的 `PHYSICAL_LAYOUT` 提供者会从所选视图中的
`/sw/uefi/uefiplat` 读取精确的 `payload` 属性，并解析受支持的文本
`[MemoryMap]` 格式。匹配的行会产生一个
`FactValue.PhysicalRegionValue(label, PhysicalRange(base, size))` 候选值。
标签匹配区分大小写且必须完全一致。`PhysicalRange` 非空，计算不含在区间内的结束地址时会检查无符号运算是否溢出。

证据方法用于标识固件声明。候选值证据指向完整的匹配文本行及其来源信息。结果的
`supportingFacts()` 包含提供者所用属性对应的类型化 `DeviceTreeProperty` 结果，其中包括该属性的精确字节和设备树来源证据。
调用方应保留报告，并检查查询状态、`complete` 标志、
所有候选值、尝试记录、诊断信息、证据方法、来源和位置。
相同的行可以共用一个候选值，同时保留各自独立的行证据。
不同的值则会作为冲突保留。

## 加载地址和 DRAM 基址

所选的 `MemoryMap` 行只是一个区域声明。库不会把它的基址直接用作
`kernel_phys_load` 或 `kernel_phys_offset`。如果视图已成功扫描且受支持，并且没有其他来源提供这些事实，则每个地址查询都有各自完整的 `NO_CANDIDATE` 结果和尝试记录。所选 FDT 观测若失败、不可用或不受支持，则会传播其终止状态和原因，而不会被报告为空的成功扫描。

因此，`NO_CANDIDATE` 表示此查询没有返回候选值。它不表示运行时地址不存在，不证明存在回退地址，也不验证设备的内存布局。该库不会选择胜出项，也不会依据调用方定义的模式解释结果。调用方若要使用唯一且可用的加载地址或偏移候选值，必须自行作出该决定并保留报告证据。

## 选择匹配的树

这里保留自 1.1.0 起弃用的 [`KernelResources.prepare`](../guides/prepared-resources_ZH.md)。分析完成前保持选定的 ELF 子项与对应 blob 的绑定，之后关闭资源。

将所选 ELF 树的文件偏移和总大小以 `UInt64` 值提供。整个过程中使用同一个来源对象。如果尚不知道这些坐标，请先检查每个已准备的 FDT 数据块的来源和大小，再选择树。匹配为空或存在歧义时，本示例会停止。

```java
KernelInput.ElfWithDeviceTrees input = (KernelInput.ElfWithDeviceTrees)
    KernelInput.elfWithDeviceTrees(source);
DeviceTreeChild child = DeviceTreeChild.elfOffset(input, childOffset, childTotalSize);
DeviceTreeView view = DeviceTreeView.base(child);
FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

PreparationOutcome preparation = KernelResources.prepare(KernelSource.elfWithDeviceTrees(source));
if (preparation instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources owner = ready.resources()) {
        var matches = owner.resources().stream()
                .filter(FdtBlob.class::isInstance)
                .map(FdtBlob.class::cast)
                .filter(b -> b.origin().root() == source)
                .filter(b -> b.origin().sourceOffset().equals(childOffset))
                .filter(b -> b.size() == childTotalSize.toBits())
                .collect(java.util.stream.Collectors.toList());
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Expected one matching ELF tree");
        }
        FdtBlob blob = matches.get(0);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
            AnalysisRequest.of(region, load, offset), List.of(), java.util.Map.of(),
            java.util.Map.of(child, blob), List.of());
        if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
            FactReport report = completed.report();
            FactResult<FactValue.PhysicalRegionValue> regionResult = report.result(region);
            FactResult<FactValue.PhysicalAddressValue> loadResult = report.result(load);
            FactResult<FactValue.PhysicalAddressValue> offsetResult = report.result(offset);
        }
    }
}
```

对于 Android，将 `KernelExtractors.analyzer()` 替换为
`AndroidKernelExtractors.analyzer()`。两个入口都会阻塞，直到返回完整报告，或带类型的已拒绝、失败或已取消结果。有关如何绑定输入的示例，请参阅
[Java 和 Android 消费方源码](../../CONTRIBUTING_ZH.md#验证制品解析)。

## 证据边界

提取到的区域不能证明固件在实际设备上采用了该配置。它不能证明内核是在该区域基址加载的，不能标识 DRAM 基址，不能确定当前激活的叠加层，也不能验证设备的运行时地址。这些说法需要独立的来源或设备证据。不会根据 `vendor_boot.kernel_addr`、`dtb_addr`、
`reserved-memory`、FDT 是否存在或区域标签推断运行时加载地址。
