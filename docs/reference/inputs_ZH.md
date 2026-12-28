# 选择来源

[English](inputs.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

将 JDK `Path` 或 `ByteBuffer` 直接传给 `KernelSource` 格式工厂。数组使用
`ByteBuffer.wrap(bytes)`。按内容选择工厂，文件名不能单独确定格式。

`ByteBuffer` 入口借用 remaining 窗口，不复制 payload，也不改变调用者游标。
阻塞调用返回、异步任务清理完成并进入终态前，或显式 prepare 得到的 `PreparedResources.close()` 完成前，调用者须
保持所有可写别名的内容稳定。只读 view 仍共享原存储；buffer 和 mapping 始终由调用者拥有。
关闭 owner 会释放它取得的资源，不会清除所有输入引用；保留的 `KernelSource` 或报告来源关系仍可能
持有借用 buffer 的底层存储。

`Path` 在使用时才打开。库拥有并关闭读取 channel，捕获长度并执行定位读取，不生成
文件快照；使用期间需保持文件内容稳定。CLI 则先创建私有文件快照，在 prepared owner
关闭后删除它。

公共 `KernelResource.readFully` 返回独立的只读 `ByteBuffer` 快照，读取长度为
1 到 `KernelResource.MAX_READ_BYTES`。BTF material 和树事件的字节访问器每次返回
独立游标，结果字节在 owner 关闭后仍可使用；公共构造器复制传入窗口。
公开接口不依赖 Okio，也不要求调用者实现字节块或读源类型。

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
