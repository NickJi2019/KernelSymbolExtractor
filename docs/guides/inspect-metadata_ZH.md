# 查询前检查元数据

[English](inspect-metadata.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

若要立即提取值，请使用[可运行示例](../tutorials/extraction_ZH.md)。

这里保留自 1.1.0 起弃用的 [`KernelResources.prepare`](prepared-resources_ZH.md)。示例需要从选定视图中读取字节。请在最后一次读取后关闭资源。

根据输入选择相应章节。示例接收一个 `ByteBuffer`
并检查一个有界视图。示例展示了资源准备成功后的处理方式。请在调用方处理其他
[准备结果](prepared-resources_ZH.md#资源由谁关闭)。

## 检查独立 BTF 表的表头

对于原始 AArch64 小端表，请使用 `btfSource`。对于 sysfs 快照，
请对相同目标使用 `KernelSource.sysfsBtf`。显式准备资源后，选取 `BtfTable` 交给分析器。`KernelBtfConversions` 的转换结果属于不同类型，不能传入
`KernelExtractors.btf()`。

```java
PreparationOutcome outcome = KernelResources.prepare(
    KernelSource.rawBtf(btfSource, BtfTarget.AARCH64_LE));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        BtfTable table = prepared.resources().stream()
                .filter(BtfTable.class::isInstance).map(BtfTable.class::cast)
                .findFirst().orElse(null);
        if (table == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ByteBuffer header = table.readFully(0, 24);
        var bytes = header.asReadOnlyBuffer();
        System.out.printf("BTF magic bytes = %02x %02x, version = %d%n",
                bytes.get(0) & 0xff, bytes.get(1) & 0xff, bytes.get(2) & 0xff);
    }
}
```

对于小端 BTF 版本 1，预期结果为 `BTF magic bytes = 9f eb, version = 1`。
此预览只读取固定头部。

## 预览符号文件

对[教程文件](../tutorials/first-symbol_ZH.md)使用 `systemMapSource`。
对于其他格式，请[选择正确的来源](../reference/inputs_ZH.md#符号文本)。
前缀可能会在一条记录中间结束。准备过程只检查第一条完整记录。运行符号查询以检查其余内容。

```java
PreparationOutcome symbols = KernelResources.prepare(
    KernelSource.systemMap(systemMapSource));
if (symbols instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        SymbolText text = prepared.resources().stream()
                .filter(SymbolText.class::isInstance).map(SymbolText.class::cast)
                .findFirst().orElse(null);
        if (text == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        int length = (int) Math.min(64L, text.size());
        if (length > 0) {
            ByteBuffer prefix = text.readFully(0, length);
            System.out.print(java.nio.charset.StandardCharsets.US_ASCII
                    .decode(prefix.asReadOnlyBuffer()));
        }
    }
}
```

教程文件不超过 64 字节，因此应显示两行。
此示例假定文本为 ASCII。

## 查找 vmlinux 中的符号表节

将 ELF 作为 `vmlinux` 提供。每个符号表都会公开其节索引和
地址空间。如果同时使用 BTF 或数据段，请保持资源持有者处于打开状态。

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.elfVmlinux(vmlinux));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof ElfSymbolTable symbols) {
                System.out.println(symbols.sectionName());
                int sectionIndex = symbols.sectionIndex();
                AddressSpace space = symbols.addressSpace(); // STATIC_VIRTUAL
            }
        }
    }
}
```
