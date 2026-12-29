# 选择来源

[English](inputs.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

将 JDK `Path` 或 `ByteBuffer` 直接传给 `KernelSource` 格式工厂。已有数组使用
`ByteBuffer.wrap(bytes)`，按内容选择输入格式。

Java 高层入口 `extract` 和 `extractAsync` 根据查询及其依赖选择来源。例如，只查 BTF 类型时，无关的 System.map 文件即使不存在也不会导致失败。规则需要符号或对象报告需要布局时，即使没有直接请求这些事实，相关来源仍可能被打开。若要检查某个来源的全部视图，仍可[显式准备资源](../guides/prepared-resources_ZH.md)。该方法自 1.1.0 起弃用。用完后请关闭返回的资源。

## 选择文件或内存输入

| 输入 | 存储与读取 | 调用者责任 |
|---|---|---|
| `Path` | 工厂不执行 I/O；使用时由库打开和关闭读取通道，入口不复制整个文件。 | 使用期间保持文件可访问、内容不变；打开文件不会冻结内容。 |
| `ByteBuffer` | 工厂固定当前位置到上限之间的窗口，不复制字节、不改变调用者游标；各读取者使用独立游标访问共享存储。 | 保持底层存储有效且内容不变，包括不能通过其他可写引用修改它。 |
| CLI 输入文件 | 每个选中的输入 ID 先创建一份私有磁盘快照，分析资源关闭后删除。 | 快照复制期间保持原文件稳定。 |

准备压缩镜像时可能创建解压临时文件。入口借用存储不表示所有解析步骤和返回结果都没有复制。

## 何时可以修改或释放输入

输入必须保持有效且内容不变，直到相应调用方式的使用终点：

| 调用方式 | 输入使用终点 | 谁关闭资源 |
|---|---|---|
| 同步 `extract` | 清理完成，调用返回或抛出异常。 | 库关闭自己的通道并删除临时文件。 |
| `extractAsync` | 任务清理完成并进入终态。 | 任务关闭自己的资源；`cancel()` 只请求停止，`task.close()` 才会等待清理。 |
| 显式 `KernelResources.prepare` | 所有借用者结束，`PreparedResources.close()` 完成。 | 调用者关闭准备结果持有者，通常使用 try-with-resources。 |

库不会释放调用者自己的缓冲区或内存映射。已完成报告中的独立值和字节快照在准备资源关闭后仍可使用，
但资源视图不能继续读取。同一个输入供多个调用或任务使用时，须等全部使用者结束后才能修改或释放。

关闭资源与回收内存是两件事。关闭准备结果持有者会释放它取得的资源，但保留的 `KernelSource` 或报告来源关系
仍可能持有借用缓冲区的底层存储。普通堆存储要等这些引用消失后才具备被 GC 回收的条件；
关闭资源不会强制 GC，也不会解除调用者自己的内存映射。

## 何时需要独立快照

| 用词 | 含义 |
|---|---|
| 稳定输入 | 调用者保证使用期间内容不变。 |
| 只读视图 | 不能通过该视图写入，其他引用仍可能修改相同存储。 |
| 独立快照 | 与原输入分离的存储，不受原输入后续修改影响。 |

本地创建且使用期间不变的数组可直接包装。只有原数组必须在提取结束前修改时，才在提交前复制一次：

```java
var source = KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes.clone()));
```

复制期间原数组也必须稳定。单独调用 `asReadOnlyBuffer()` 不会生成快照。
如果文件无法在分析期间保持稳定，应先完整复制到私有文件，再把其 `Path` 交给库。

公共 `KernelResource.readFully` 返回独立的只读 `ByteBuffer` 快照，读取长度为
1 到 `KernelResource.MAX_READ_BYTES`。BTF 材料和树事件的字节访问器每次只创建独立游标，不重复复制结果字节；
公共字节结果构造器复制传入窗口。继续阅读[结果处理](../guides/reading-results_ZH.md)。

## 符号文本

| 输入                       | 工厂                          | 查询地址空间                           |
|----------------------------|-------------------------------|----------------------------------------|
| 构建产物中的 System.map    | `systemMap(source)`           | `STATIC_VIRTUAL`                       |
| 保存的 /proc/kallsyms      | `procKallsyms(source)`        | `RUNTIME_VIRTUAL`                      |
| 其他已保存的 kallsyms 文本 | `kallsymsText(source, space)` | 使用生成文件时的地址空间               |

构建地址和运行时地址可能不同。如果快照隐藏了地址，仅凭符号名无法还原缺失的值。

对于构建时生成的符号表、ELF vmlinux 或 Image 中的原生地址（包括启动容器内的 Image），使用 `STATIC_VIRTUAL`。
`TEXT_RELATIVE` 表示同一来源中相对于 `_text` 的距离。它要求存在可用、无歧义且非零的基址，并且该基址不高于符号地址。在[示例](../tutorials/extraction_ZH.md#符号)中，
`0x1020 - 0x1000 = 0x20`。仅有这个差值无法确定文件中的字节位置。

## 内核镜像

| 输入                                      | 工厂                        | 查找内容                         |
|-------------------------------------------|-----------------------------|----------------------------------|
| 含有内核负载的 Android boot v3/v4         | `androidBoot(source)`       | 内嵌 BTF、内核符号和按规则分析的 ARM64 指令               |
| ARM64 Image、原始格式、gzip 或旧版 LZ4    | `arm64Image(source)`        | 内嵌 BTF、内核符号和按规则分析的 ARM64 指令               |
| ELF vmlinux                               | `elfVmlinux(source)`        | BTF 节和 ELF 符号表               |
| 独立 BTF 字节                             | `rawBtf(source, target)`    | 类型、布局、成员和枚举值           |
| 已保存的 /sys/kernel/btf/vmlinux          | `sysfsBtf(source, target)`  | 与原始 BTF 相同的类型查询           |

可识别的镜像可能缺少其中任一表。独立的 BTF 快照不同于有时也名为 vmlinux 的 ELF 文件。请提供生成这些字节的内核所对应的 BTF target。

对于初始化数据，[提供 Image 映射](../guides/initialized-data_ZH.md)。
虚拟地址不能直接用作字节索引。

## 格式边界

- **Boot 和 Image。** Android boot reader 要求头版本为 3 或 4，并且包含内核负载。只有 ramdisk 的镜像无法提供 Image。ARM64 解码器接受原始字节、一个 gzip 成员或一个旧版 LZ4 帧。不支持新版 LZ4 帧和串接的压缩流。
- **ELF vmlinux。** 节准备要求 ELF64 AArch64、版本 1、大小端格式之一，且类型为 `ET_EXEC` 或 `ET_DYN`。可重定位模块（`ET_REL`）不在此路径支持范围内。查找带有其链接字符串表的常规符号表，以及单独的 BTF 节。被剥离符号的文件可能缺少其中任一项。
- **独立 BTF。** 根据生成内核声明 `BtfTarget.AARCH64_LE` 或 `BtfTarget.AARCH64_BE`。该 target 与运行 Java 应用的机器无关。

## 设备树

单个 blob 使用 `rawFdt`，厂商启动容器使用 `vendorBoot`，覆盖表使用 `dtbo`，内嵌设备树使用 `elfWithDeviceTrees`。
按设备所需的顺序[选择基础树和覆盖树](../guides/device-trees_ZH.md)。一个容器可以包含多个选项。

[命名的物理区域](physical-layout_ZH.md)描述固件声明。
它本身无法确定运行中内核使用的地址。

## 哪些输入可以回答我的问题？

| 问题                   | 所需材料                                                              | 重要限制                                                                             |
|------------------------|-----------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| 符号地址               | System.map、kallsyms、ELF 符号，或含内嵌符号的 Image                  | 使用提供者的地址空间。隐藏的地址无法从名称还原。                                     |
| 类型大小、成员偏移或枚举 | 独立 BTF，或 ELF 或 Image 内的 BTF                                  | 类型信息缺失时，查询可能无法得到答案。                                               |
| 通过指令查询成员偏移或布尔值 | 已准备的 ARM64 Image 和规则所需的符号 | [Code](../guides/code-provider_ZH.md) 需要显式配置匹配的规则。ELF 代码视图不适用。 |
| 已初始化对象           | Image 字节、映射、相对符号和布局                                      | 所有依赖项必须一致。参见[示例](../guides/initialized-data_ZH.md)。                       |
| 节点或属性             | 已选定的 FDT 及按序排列的任意覆盖树                                    | 库无法替你选择当前生效的板级配置。                                                   |
| 命名的固件区域         | 含有受支持 MemoryMap 属性的已选定设备树                                | 声明无法确定运行时地址。                                                             |
| 检查已保存的 /proc/iomem 文本 | 作为 `IomemText` 准备的 `KernelSource.iomem(source)`                  | 仅凭范围标签无法确定内核加载地址。                                                   |

Android 启动容器必须包含可供 Image 查询使用的有效负载。
对于节，请选择 `elfVmlinux`。对于内嵌设备树，请选择 `elfWithDeviceTrees`。
这些工厂针对同一容器回答不同的问题。
