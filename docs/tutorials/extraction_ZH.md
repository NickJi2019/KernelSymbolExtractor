# 运行提取示例

[English](extraction.md) · **简体中文**

[文档首页](../README_ZH.md) · [安装 KSE](../guides/installation_ZH.md) · [API 入口](../reference/api_ZH.md)

在仓库根目录使用 JDK 21 运行此命令。它使用 Maven Central 上的 `1.1.0` 版本和[随附的合成文件](../../samples/first-symbol/shared)。这些文件很小，可以读入内存。无需设备。

```sh
./gradlew -q -p samples/first-symbol/java run --args=all
```

这条命令依次运行六种提取能力，最后演示流式扫描。可以用下表核对部分输出。

| 能力 | 预期输出 |
|---|---|
| Symbol | `example_start = 0x1020` |
| BTF | `sizeof(sample) = 8` |
| Code | `sample_answer.returns_42 = true` |
| StaticData | `sample_default.counter = 90` |
| DeviceTree | `model = Example Board` |
| PhysicalLayout | `DemoPool = 0x2000 size 0x100` |

启动镜像和物理布局示例还会有意查询输入中缺失的信息，因此部分行会显示 `NO_CANDIDATE`。

[符号](#符号) · [BTF](#btf-类型) · [Code](#code) · [启动镜像](#启动镜像) ·
[初始化数据](#初始化数据) · [设备树](#设备树) ·
[物理布局](#物理布局) · [流式扫描](#流式扫描)

## 使用自己的文件

在仓库根目录运行任一命令。将路径和名称替换为自己文件的路径和其中的名称。Gradle 会从 `samples/first-symbol/java` 解析这些相对路径。从任意示例目录运行时都可以使用绝对路径。

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/boot.img sample_default sample'
```

符号查询会输出 `0x1020`。第二条命令会输出符号表缺失信息，以及一个可用的类型大小。遇到[文件不可读、格式错误或名称缺失](../guides/reading-results_ZH.md#为什么会得到-no_candidate)时，请查看结果旁边的原因。

## 在项目中使用这些示例

在使用[核心库依赖](../guides/installation_ZH.md#jvm)的 Java 17 项目中，将以下两个示例类复制到 `src/main/java/example/`。它们属于应用代码，与已发布的库分开。

- [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java) 为小型字节数组创建快照，并格式化缺失结果。
- [Examples.java](../../samples/first-symbol/common/example/Examples.java) 包含两个平台共用的查询和结果处理逻辑。

将[共享目录](../../samples/first-symbol/shared)复制到 `build.gradle.kts` 所在目录。在 `src/main/java/example/TryExamples.java` 保存下面的启动类。以项目根目录为工作目录运行 `example.TryExamples.main`。此启动类中的所有路径都从 `shared/` 开始。KSE 读取文件期间，请勿修改底层文件。

```java
package example;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.ByteBuffer;

public class TryExamples {
    public static void main(String[] args) throws IOException {
        var map = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/System.map")));
        var types = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/types.btf")));
        var boot = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/boot.img")));
        var objects = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/objects.map")));
        var board = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/board.dtb")));
        Examples.symbols(map, "example_start", UInt64.fromBits(0x1010));
        Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE");
        Examples.code();
        Examples.boot(boot, "sample_default", "sample");
        Examples.initialized(boot, objects, "sample_default", "sample", UInt64.fromBits(0));
        Examples.tree(board, "/memory@1000", "model");
        Examples.physical(board, "DemoPool");
        Examples.scanSymbols(map, "example_");
        Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample");
        Examples.scanTree(board);
    }
}
```

只保留需要的调用。在 [Android](android_ZH.md#复用其他查询) 上，用应用持有的 `ByteBuffer` 替代 桌面示例中的文件读取调用。

### 如何读取每个结果

以下方法摘自 `Examples.java`。示例会对每个结果分别检查 `usable()`。如果结果缺失，就会打印尝试记录，同时保留其他查询的可用性。

```java
static <T extends FactValue> Optional<T> answer(String label, FactResult<T> result) {
    if (!result.usable()) {
        System.out.println(label + " = " + FirstSymbol.explain(result));
        return Optional.empty();
    }
    return Optional.of(result.candidates().get(0).value());
}

static String hex(UInt64 value) {
    return "0x" + Long.toUnsignedString(value.toBits(), 16);
}
```

这是 `FirstSymbol.java` 中的诊断格式化方法。

```java
public static String explain(FactResult<?> result) {
    var message = new StringBuilder()
            .append(result.state()).append(" (complete=").append(result.complete()).append(")");
    for (var attempt : result.attempts()) {
        message.append("\n  ").append(attempt.state());
        if (!"none".equals(attempt.reason().value())) {
            message.append(" ").append(attempt.reason());
        }
    }
    for (var diagnostic : result.diagnostics()) {
        message.append("\n  diagnostic = ").append(diagnostic);
    }
    if (!result.candidates().isEmpty() || !result.recoveredCandidates().isEmpty()) {
        message.append("\n  candidates = ").append(result.candidates().size())
                .append(", recovered = ").append(result.recoveredCandidates().size());
    }
    return message.toString();
}
```

在应用中保留报告，以便检查[冲突值、恢复的候选值和依赖项](../guides/reading-results_ZH.md#诊断结果)。

## 符号

`Examples.symbols(map, "example_start", UInt64.fromBits(0x1010))` 会读取[两行符号表](../../samples/first-symbol/shared/System.map)。第三个参数是查询相邻符号时使用的起始地址。改写此方法时，可以提供自己的地址，也可以省略该查询。

```java
public static void symbols(ByteBuffer input, String name, UInt64 after) {
    var source = KernelSource.systemMap(input);
    var address = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
    var relative = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
    var next = FactQuery.symbolNeighbor(after, AddressSpace.STATIC_VIRTUAL,
            SymbolNeighborDirection.AFTER);
    var report = KernelExtractors.extract(source, address, relative, next);
    answer(name, report.result(address)).ifPresent(value ->
            System.out.println(name + " = " + hex(value.value())));
    answer("relative to _text", report.result(relative)).ifPresent(value ->
            System.out.println("relative to _text = " + hex(value.value())));
    answer("neighbor", report.result(next)).ifPresent(value -> {
        for (var alias : value.aliases()) {
            System.out.println("after " + hex(after) + " = " + alias.name());
        }
    });
}
```

```text
example_start = 0x1020
relative to _text = 0x20
after 0x1010 = example_start
```

相邻符号的地址可能对应多个别名。相对值表示与 `0x1000` 处 `_text` 的距离。对于保存的 kallsyms，[选择生成文件时使用的地址空间](../reference/inputs_ZH.md#符号文本)。

## BTF 类型

`Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE")` 会读取[小端 BTF 表](../../samples/first-symbol/shared/types.btf)。依次传入生成该表的目标平台、结构体名、成员名、枚举类型和枚举常量。这里的大小和偏移量均以字节为单位。

```java
public static void types(ByteBuffer input, BtfTarget target, String type, String member,
                         String enumType, String constant) {
    var source = KernelSource.rawBtf(input, target);
    var size = FactQuery.typeSize(type);
    var offset = FactQuery.memberOffset(type, member);
    var layout = FactQuery.structLayout(type);
    var enumValue = FactQuery.enumValue(enumType, constant);
    var report = KernelExtractors.extract(source, size, offset, layout, enumValue);
    answer("sizeof(" + type + ")", report.result(size)).ifPresent(value ->
            System.out.println("sizeof(" + type + ") = " + value.value().toUnsignedString()));
    answer(member + " offset", report.result(offset)).ifPresent(value ->
            System.out.println(member + " offset = " + value.value().toUnsignedString()));
    answer("layout", report.result(layout)).ifPresent(value -> {
        for (var field : value.layout().members()) {
            System.out.println("member = " + field.name());
        }
    });
    answer(enumType + "." + constant, report.result(enumValue)).ifPresent(value ->
            System.out.println(enumType + "." + constant + " = " + value.value()));
}
```

```text
sizeof(sample) = 8
counter offset = 4
member = counter
Mode.ACTIVE = 7
```

对于保存的 sysfs 表，使用 `KernelSource.sysfsBtf(input, target)`。对于 ELF vmlinux，使用 `KernelSource.elfVmlinux(input)`。

自 1.1.0 起还可以[同时查询 System.map 中的符号和 BTF 中的类型大小](../guides/async-extraction_ZH.md#同时处理多个来源)，由库自动调度独立来源。

## Code

`Examples.code()` 回答一个布尔问题：合成函数 `sample_answer` 的所有正常返回路径都返回 42 吗？

示例在内存中构造一个 512 字节的 ARM64 Image 和一份符号表。函数只有两条指令。规则描述预期的返回值，查询通过相同的键取得答案。使用配置了规则的提取器调用 `extract`，默认入口没有规则。

```java
public static void code() {
    // A synthetic ARM64 Image with one function at byte 256.
    var image = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
    image.putLong(16, image.capacity());
    image.putInt(56, 0x644d5241); // ARM64 Image magic
    image.putInt(256, 0x52800540); // mov w0, #42
    image.putInt(260, 0xd65f03c0); // ret
    var symbols = "0000000000001000 T _text\n0000000000001100 T sample_answer\n";
    var sources = List.of(
            KernelSource.arm64Image(ByteBuffer.wrap(image.array())),
            KernelSource.systemMap(ByteBuffer.wrap(symbols.getBytes(StandardCharsets.US_ASCII))));

    var query = FactQuery.codePredicate("sample_answer.returns_42");
    var rule = CodeRules.codePredicate(query.key(), CodePatterns.returnsAll(
            CodePatterns.scope("sample_answer"), CodePatterns.argument(0), CodePatterns.u32(42)));
    var extractor = KernelExtractors.withCodeRules(new CodeRuleSet(List.of(rule)));
    var result = extractor.extract(sources, query).result(query);
    answer(query.key(), result).ifPresent(flag ->
            System.out.println(query.key() + " = " + flag.value()));
}
```

输出为 `sample_answer.returns_42 = true`。把示例函数中的 `0x52800540` 换成 `0x52800560`，让它返回 43，保留原规则，结果就会变成 `false`。这两种结果都有明确的布尔值。若没有可用候选，`answer` 会打印原因。

参见[读取 Code 报告](../guides/code-provider_ZH.md#read)和[编写规则](../guides/code-rules_ZH.md)。

## 启动镜像

`Examples.boot(boot, "sample_default", "sample")` 会在一次阻塞调用中查询符号和类型。[启动容器](../../samples/first-symbol/shared/boot.img)包含一个 ARM64 Image，其中有前述 BTF 表，但没有嵌入符号表。

```java
public static void boot(ByteBuffer input, String name, String type) {
    var source = KernelSource.androidBoot(input);
    var symbol = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
    var size = FactQuery.typeSize(type);
    var report = KernelExtractors.extract(source, symbol, size);
    var address = report.result(symbol);
    System.out.println(name + " = " + (address.usable()
            ? hex(address.candidates().get(0).value().value()) : FirstSymbol.explain(address)));
    var bytes = report.result(size);
    System.out.println("sizeof(" + type + ") = " + (bytes.usable()
            ? bytes.candidates().get(0).value().value().toUnsignedString() : FirstSymbol.explain(bytes)));
}
```

```text
sample_default = NO_CANDIDATE (complete=false)
  UNAVAILABLE symbol.no_table
sizeof(sample) = 8
```

符号搜索并不完整，但类型大小仍然可用。可以与[无效容器](../guides/reading-results_ZH.md#为什么会得到-no_candidate)的情况对照。对于已解码的 Image，使用 `KernelSource.arm64Image(input)`。也可以使用[受支持的压缩 Image](../reference/inputs_ZH.md#格式边界)。

## 初始化数据

从这里开始，示例需要显式指定镜像偏移、绑定树子项或取得流式扫描视图，因此保留自 1.1.0 起弃用的 [`KernelResources.prepare`](../guides/prepared-resources_ZH.md)。每个 try-with-resources 块都在最后一次读取后关闭资源。普通事实查询请沿用前面的直接调用示例。

`Examples.initialized(boot, objects, "sample_default", "sample", UInt64.fromBits(0))` 使用[配套的符号表](../../samples/first-symbol/shared/objects.map)，提供上一次查询缺少的位置。布局由 BTF 提供。最后一个参数是调用方已知的 `_text` 在已解码 Image 中的位置。整个请求期间都要保持两个资源持有者处于打开状态。

```java
public static void initialized(ByteBuffer boot, ByteBuffer map, String name,
                               String type, UInt64 textImageOffset) throws IOException {
    try (var kernel = prepare(KernelSource.androidBoot(boot));
         var symbols = prepare(KernelSource.systemMap(map))) {
        var image = only(kernel, Arm64Image.class);
        var text = only(symbols, SymbolText.class);
        var layout = FactQuery.structLayout(type);
        var position = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
        var object = FactQuery.initializedObject(name, type);
        var request = AnalysisRequest.of(layout, position, object);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(image, text), Map.of(image, textImageOffset), List.of());
        var report = completed(outcome);
        var decoded = answer(name, report.result(object));
        if (!decoded.isPresent()) {
            answer("layout", report.result(layout));
            answer("position", report.result(position));
            return;
        }
        for (var member : decoded.get().value().members()) {
            var field = name + "." + member.layout().name();
            if (member.read() instanceof MemberResult.Value read
                    && read.value() instanceof InitializedValue.IntegerValue integer) {
                System.out.println(field + " = " + integer.bits().toUnsignedString());
            } else {
                System.out.println(field + " = " + member.read());
            }
        }
    }
}
```

```text
sample_default.counter = 90
```

该成员从 Image 的字节位置 `0 + (0x1040 - 0x1000) + 4 = 68` 开始。其小端字节为 `5a 00 00 00`。示例将整数位按无符号数输出。只有这个样例文件保证 `_text` 从零开始。参阅 [Image 映射](../guides/initialized-data_ZH.md)和[资源准备辅助方法](#资源准备辅助方法)。

## 设备树

`Examples.tree(board, "/memory@1000", "model")` 会选择一个节点，并选择根节点上的一个独立属性。[设备树源文件](../../samples/first-symbol/shared/board.dts)定义了一棵树。使用同一个来源对象进行选择和准备，将子项 0 绑定到其已准备的 FDT 数据块。

```java
public static void tree(ByteBuffer source, String path, String property) throws IOException {
    var selected = KernelSource.rawFdt(source);
    var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
    var view = DeviceTreeView.base(child);
    try (var owner = prepare(selected)) {
        var blob = only(owner, FdtBlob.class);
        var node = FactQuery.deviceTreeNode(view, path);
        var rootProperty = FactQuery.deviceTreeProperty(view, "/", property);
        var compatible = FactQuery.deviceTreeCompatible(view, "/");
        var memory = FactQuery.deviceTreeMemory(view);
        var reserved = FactQuery.deviceTreeReservedMemory(view);
        var request = AnalysisRequest.of(node, rootProperty, compatible, memory, reserved);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(), Map.of(), Map.of(child, blob), List.of());
        var report = completed(outcome);
        answer("node", report.result(node)).ifPresent(value ->
                System.out.println("node = " + value.path()));
        answer(property, report.result(rootProperty)).ifPresent(value -> {
            byte[] bytes = value.bytes();
            if (property.equals("model") && bytes.length > 0 && bytes[bytes.length - 1] == 0) {
                var model = new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
                System.out.println("model = " + model);
            } else {
                System.out.println(property + " length = " + bytes.length);
            }
        });
        answer("compatible", report.result(compatible)).ifPresent(value ->
                System.out.println("compatible = " + value.values()));
        answer("memory", report.result(memory)).ifPresent(value -> {
            for (var range : value.ranges()) {
                System.out.println("memory = " + hex(range.base()) + " size " + hex(range.size()));
            }
        });
        answer("reserved", report.result(reserved)).ifPresent(value -> {
            for (var range : value.ranges()) {
                System.out.println("reserved = " + hex(range.base()) + " size " + hex(range.size()));
            }
        });
    }
}
```

```text
node = /memory@1000
model = Example Board
compatible = [example,board]
memory = 0x1000 size 0x4000
reserved = 0x1000 size 0x200
```

`model` 是以 NUL 结尾的字符串。对于其他根属性，示例会报告字节长度，因为它们可以包含任意字节。对于包含多棵树的容器，[选择基础树和叠加层](../guides/device-trees_ZH.md)。

## 物理布局

`Examples.physical(board, "DemoPool")` 会按标签选择 `/sw/uefi/uefiplat` 下 `payload` 属性中的固件 `[MemoryMap]` 行。它的基址与上面的 reserved-memory 节点不同。

```java
public static void physical(ByteBuffer source, String label) throws IOException {
    var selected = KernelSource.rawFdt(source);
    var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
    var view = DeviceTreeView.base(child);
    try (var owner = prepare(selected)) {
        var blob = only(owner, FdtBlob.class);
        var region = FactQuery.physicalRegion(view, label);
        var load = FactQuery.kernelPhysicalLoad(view);
        var offset = FactQuery.kernelPhysicalOffset(view);
        var request = AnalysisRequest.of(region, load, offset);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(), Map.of(), Map.of(child, blob), List.of());
        var report = completed(outcome);
        answer(label, report.result(region)).ifPresent(value -> {
            var range = value.range();
            System.out.println(label + " = " + hex(range.base()) + " size " + hex(range.size()));
        });
        answer("kernel load", report.result(load)).ifPresent(value ->
                System.out.println("kernel load = " + hex(value.value())));
        answer("physical offset", report.result(offset)).ifPresent(value ->
                System.out.println("physical offset = " + hex(value.value())));
    }
}
```

```text
DemoPool = 0x2000 size 0x100
kernel load = NO_CANDIDATE (complete=true)
  MISS physical_layout.value_not_observed
physical offset = NO_CANDIDATE (complete=true)
  MISS physical_layout.value_not_observed
```

该行说明了一个已声明区域。另外两个查询需要单独的证据。参阅[物理布局及其限制](../reference/physical-layout_ZH.md)。

## 流式扫描

`Examples.scanSymbols(map, "example_")` 会统计匹配记录。`Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample")` 会统计标量候选事件。`Examples.scanTree(board)` 会统计节点。每个回调都在调用期间运行。所有计数都应视为暂定值。`Completed` 表示已有摘要，但其中的提供者仍可能报告失败。

示例会在输出最终计数前检查提供者终态、来源计数和部分事实事件。计数描述的是事件。应使用类型化结果的 `usable()` 来判断是否采用某个值。有效的 `1000 T sample` 行后面若跟着格式错误的 `BAD` 行，仍可能在出现 `symbol.text_malformed` 之前发出匹配项。示例会将该计数标记为不完整。

```java
public static void scanSymbols(ByteBuffer input, String fragment) throws IOException {
    try (var owner = prepare(KernelSource.systemMap(input))) {
        var text = only(owner, SymbolText.class);
        var selection = new SymbolSelection.AllFragments(List.of(fragment), SymbolFilter.any());
        var count = new ScanCount();
        var outcome = KernelExtractors.scanSymbols(text, selection, record -> {
            count.check(record);
            if (record instanceof KernelRecord.SymbolMatch) count.observed++;
        });
        count.print("matching symbol records", outcome);
    }
}
```

```java
public static void scanTypes(ByteBuffer input, BtfTarget target, String type) throws IOException {
    try (var owner = prepare(KernelSource.rawBtf(input, target))) {
        var table = only(owner, BtfTable.class);
        var request = AnalysisRequest.of(FactQuery.typeSize(type));
        var call = new ProviderCall<>(KernelExtractors.btf(), table);
        var count = new ScanCount();
        var outcome = KernelExtractors.scan(request, call, record -> {
            count.check(record);
            if (record instanceof KernelRecord.ScalarCandidate) count.observed++;
        });
        count.print("BTF scalar observations", outcome);
    }
}
```

```java
public static void scanTree(ByteBuffer input) throws IOException {
    try (var owner = prepare(KernelSource.rawFdt(input))) {
        var blob = only(owner, FdtBlob.class);
        var count = new ScanCount();
        var outcome = KernelExtractors.scanDeviceTree(blob, record -> {
            if (record instanceof DeviceTreeRecord.Node) count.observed++;
        });
        count.print("nodes", outcome);
    }
}
```

```java
// The callbacks are synchronous. Keep only a counter and the first failure reason.
static final class ScanCount {
    long observed;
    String problem;

    void check(KernelRecord record) {
        if (problem != null) return;
        if (record instanceof KernelRecord.SourceEnd end && end.state() != SourceState.READY) {
            problem = end.state() + " " + end.reason();
        } else if (record instanceof KernelRecord.FactEnd.Partial partial) {
            problem = "PARTIAL " + partial.reason();
        }
    }

    void print(String label, ExtractionOutcome<AnalysisSummary> outcome) {
        if (!(outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> done)) {
            System.out.println(label + " unavailable: " + outcome);
            return;
        }
        var summary = done.report();
        var sources = summary.sourceCounts();
        boolean ready = problem == null && !summary.providers().isEmpty()
                && sources.getOrDefault(SourceState.READY, 0L) > 0;
        for (var provider : summary.providers()) {
            if (provider.terminal() != ProviderTerminalState.COMPLETED) {
                ready = false;
                System.out.println(provider.kind() + " " + provider.terminal() + " " + provider.reason());
            }
        }
        for (var entry : sources.entrySet()) {
            if (entry.getKey() != SourceState.READY && entry.getValue() > 0) ready = false;
        }
        if (ready) {
            System.out.println(label + " = " + observed);
        } else {
            if (problem != null) System.out.println(problem);
            System.out.println(label + " incomplete, observed = " + observed + ", sources = " + sources);
        }
    }
}
```

```text
matching symbol records = 1
BTF scalar observations = 1
nodes = 7
```

## 资源准备辅助方法

`Examples.java` 中的这些方法负责准备、选择和处理终态结果。对于给定类型，`only` 预期恰好有一个资源，与随附文件中的情况一致。如果匹配项为零个或多个，请检查 `owner.attempts()` 并选择目标资源。准备或分析失败时，此示例会停止。所有读取完成前，都要保持每个资源持有者处于打开状态。

```java
static PreparedResources prepare(KernelSource source) {
    var outcome = KernelResources.prepare(source);
    if (outcome instanceof PreparationOutcome.Ready ready) return ready.resources();
    throw new IllegalStateException(outcome.toString());
}

static <T> T only(PreparedResources owner, Class<T> type) {
    var matches = owner.resources().stream().filter(type::isInstance)
            .collect(java.util.stream.Collectors.toList());
    if (matches.size() != 1) throw new IllegalStateException(owner.attempts().toString());
    return type.cast(matches.get(0));
}

static CombinedFactReport completed(ExtractionOutcome<CombinedFactReport> outcome) {
    if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
        return done.report();
    }
    throw new IllegalStateException(outcome.toString());
}
```

接下来可以[处理失败和冲突候选值](../guides/reading-results_ZH.md)，或[在多个请求中复用 Image](../guides/reuse-image_ZH.md)。
