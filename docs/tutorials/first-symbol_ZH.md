# 第一次查询符号

[English](first-symbol.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

## 运行随附示例

使用 JDK 21，在仓库根目录运行以下命令。[Java 项目](../../samples/first-symbol/java)
会从 Maven Central 解析 KSE 1.1.0，加载随附文件并打印 `0x1020`。

```sh
./gradlew -q -p samples/first-symbol/java run
```

若要使用自己的映射文件，请在此命令中替换文件路径和符号名称。Gradle 会在
`samples/first-symbol/java` 中运行示例。也可以使用绝对路径。

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
```

## 在自己的项目中查询符号

这个独立版本将适配器、查询逻辑和 `main` 放在同一个文件中。
它使用默认包。仓库中的示例将同一个辅助方法放在 `example` 包中，
并将启动器单独存放。任选一种布局即可。

从一个 Java 17 项目开始，并添加[核心库依赖](../guides/installation_ZH.md)。
此示例使用虚构的符号和一个小型本地文本文件。

在工作目录中创建 `System.map`，写入以下两行。

```text
0000000000001000 T _text
0000000000001020 T example_start
```

将下面的内容保存为 Java 源代码目录中的 `FirstSymbol.java`。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public class FirstSymbol {
    public static ArtifactSource snapshot(byte[] input) {
        byte[] bytes = input.clone();
        return () -> new ArtifactSource.ReadLease() {
            public long size() {
                return bytes.length;
            }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > bytes.length - length) {
                    throw new IOException("Invalid read range");
                }
                var window = ByteBuffer.wrap(bytes, (int) offset, length);
                return ByteChunk.copyOf(window.asReadOnlyBuffer());
            }

            public void close() {
            }
        };
    }

    public static String lookup(ArtifactSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
        var result = report.result(query);
        if (!result.usable()) {
            var message = new StringBuilder(explain(result));
            for (var candidate : result.candidates()) {
                long bits = candidate.value().value().toBits();
                message.append("\n  candidate = 0x").append(Long.toUnsignedString(bits, 16));
            }
            return message.toString();
        }
        var address = result.candidates().get(0).value();
        return "0x" + Long.toUnsignedString(address.value().toBits(), 16);
    }

    /** Explain an unusable result without guessing which candidate to trust. */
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

    public static void main(String[] args) throws IOException {
        byte[] bytes = Files.readAllBytes(Path.of("System.map"));
        System.out.println(lookup(snapshot(bytes), "example_start"));
    }
}
```

对于独立的 Gradle 项目，将 `FirstSymbol.java` 放在 `src/main/java/`
下，并将 `System.map` 放在此 `build.gradle.kts` 同一目录中。

```kotlin
plugins { application }
repositories { mavenCentral() }
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
application { mainClass.set("FirstSymbol") }
```

使用应用项目自带的 Gradle Wrapper运行 `./gradlew -q run`，或者以包含 `System.map` 的目录
作为工作目录运行 `FirstSymbol.main`。预期输出为 `0x1020`，即第二行中的静态虚拟地址。第一个
`value()` 会将候选值解包为带类型的地址。第二个会给出其无符号数值。只需将查询的名称改为
`example_missing`，即可看到名称不存在与文件不可读之间的差异。

```text
NO_CANDIDATE (complete=true)
  MISS symbol.not_found
```

如果文件无法读取，KSE 收到任何输入之前，`Files.readAllBytes` 就会抛出 `IOException`。
[文件适配器](#不复制文件读取大文件) 会在 KSE 内打开文件，因此打开失败时会报告 `resource.open_failed`。

自 1.1.0 起，可以保留同一个来源和查询，[改在后台提取并读取进度](../guides/async-extraction_ZH.md)。

## 为什么需要适配器？

KSE 会请求字节范围。每次调用 `openRead()` 都必须返回一个新的读取租约，
其大小和内容保持固定。KSE 会关闭该读取租约。此示例会在内存中保留私有副本，
因此关闭时无需执行任何操作。

对于大文件，应针对稳定的文件快照执行定位读取，而不要复制整个文件。读取完整的请求范围，
否则就抛出 `IOException`。每个读取租约都应关闭自己的句柄。只要应用程序仍需要该来源，
就应让它保持可用。

接下来，[尝试启动镜像或其他输入](extraction_ZH.md)，或
[学习如何处理部分结果](../guides/reading-results_ZH.md)。

## 不复制文件读取大文件

将此方法添加到 `FirstSymbol`。把 `main` 中的两条语句替换为
`System.out.println(lookup(file(Path.of("System.map")), "example_start"));`。
在磁盘上使用输入的私有不可变副本。打开通道并不能保证各个读取租约期间文件内容或路径不变。

```java
static ArtifactSource file(Path path) {
    return () -> {
        var channel = java.nio.channels.FileChannel.open(path);
        final long size;
        try {
            size = channel.size();
        } catch (IOException failure) {
            try { channel.close(); } catch (IOException close) { failure.addSuppressed(close); }
            throw failure;
        }
        return new ArtifactSource.ReadLease() {
            public long size() { return size; }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size - length) {
                    throw new IOException("Invalid read range");
                }
                var buffer = ByteBuffer.allocate(length);
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer, offset + buffer.position()) <= 0) {
                        throw new IOException("Incomplete file read");
                    }
                }
                return ByteChunk.copyOf(buffer.flip().asReadOnlyBuffer());
            }

            public void close() throws IOException { channel.close(); }
        };
    };
}
```

## 查看冲突

将 `main` 的方法体替换为以下内容。第二个快照会故意与第一个不一致。预期会得到
`CONFLICT`，随后是顺序不确定的两个地址。请保留两者以便诊断。

```java
var first = snapshot(Files.readAllBytes(Path.of("System.map")));
var second = snapshot("0000000000001030 T example_start\n"
        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var result = KernelExtractors.extract(java.util.List.of(
        KernelSource.systemMap(first), KernelSource.systemMap(second)), query).result(query);
System.out.println(result.state());
for (var candidate : result.candidates()) {
    System.out.println("0x" + Long.toUnsignedString(candidate.value().value().toBits(), 16));
}
```
