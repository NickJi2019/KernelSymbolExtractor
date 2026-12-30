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

添加[核心库依赖](../guides/installation_ZH.md#jvm)，使用 Java 17 或更高版本。以下程序直接传入文件路径，
无需来源适配器，也不预先将整个文件读入内存。

在工作目录创建 `System.map`，写入两行虚构符号：

```text
0000000000001000 T _text
0000000000001020 T example_start
```

将以下内容保存为 `src/main/java/FirstSymbol.java`：

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.file.Path;

public class FirstSymbol {
    public static void main(String[] args) {
        var source = KernelSource.systemMap(Path.of("System.map"));
        var name = args.length == 0 ? "example_start" : args[0];
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(source, query);
        var result = report.result(query);
        if (result.usable()) {
            var address = result.candidates().get(0).value().value();
            System.out.println("0x" + Long.toUnsignedString(address.toBits(), 16));
        } else {
            System.out.println(result.state() + " complete=" + result.complete());
            result.attempts().forEach(attempt ->
                    System.out.println(attempt.state() + " " + attempt.reason().value()));
        }
    }
}
```

将 `System.map` 放在应用的 `build.gradle.kts` 旁边：

```kotlin
plugins { application }
repositories { mavenCentral() }
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
application { mainClass.set("FirstSymbol") }
```

使用应用自己的 Gradle Wrapper 执行 `./gradlew -q run`，或以包含 `System.map` 的目录为工作目录运行 `FirstSymbol.main`。
预期输出为 `0x1020`。KSE 按需读取文件，并在同步调用结束前关闭自己的读取通道。

## 判断结果

`usable()` 为 true 时才读取候选值。报告成功返回，不代表每个查询都有可用值。
将程序参数设为 `example_missing`（`./gradlew -q run --args=example_missing`），预期输出：

```text
NO_CANDIDATE complete=true
MISS symbol.not_found
```

文件无法打开时，调用可能抛出 `KernelExtractionException` 并包含 `resource.open_failed`；取消则与提取失败分开处理。
完整处理方式见[调用是否返回了报告](../guides/reading-results_ZH.md#调用是否返回了报告)。
`complete()` 表示覆盖情况，不替代 `usable()`；详见[结果判断表](../guides/reading-results_ZH.md#什么时候可以直接取值)。

## 输入的所有权

本例使用同步调用，文件只需保持有效且内容稳定到 `extract` 返回或抛出异常。
若改用[异步提取](../guides/async-extraction_ZH.md)，必须等到任务清理完成并进入终态；请求取消不表示已经结束。
三种调用方式的统一规则见[输入释放时机](../reference/inputs_ZH.md#何时可以修改或释放输入)。

## 不复制文件读取大文件

上面的 `Path` 入口也适用于大文件，无需先调用 `Files.readAllBytes`。
打开文件不会冻结内容，使用期间仍须保持稳定。压缩镜像的准备过程可能创建解压临时文件。

已有字节数组时，直接使用 `KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes))`。
只在原数组必须提前复用或修改时制作独立副本，见[何时需要独立快照](../reference/inputs_ZH.md#何时需要独立快照)。

## 查看冲突

将 `main` 的方法体替换为以下内容。第二个来源故意提供不同地址，预期得到 `CONFLICT` 及顺序不确定的两个候选。
这里列出候选用于诊断，不选择其中一个作为可用值。

```java
var first = KernelSource.systemMap(Path.of("System.map"));
var bytes = "0000000000001030 T example_start\n"
        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
var second = KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes));
var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var result = KernelExtractors.extract(java.util.List.of(first, second), query).result(query);
System.out.println(result.state());
for (var candidate : result.candidates()) {
    System.out.println("0x" + Long.toUnsignedString(candidate.value().value().toBits(), 16));
}
```
