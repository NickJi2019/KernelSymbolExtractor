# Kernel Symbol Extractor

[English](README.md) · **简体中文** · [v1.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v1.1.0)

用命令行、Java、Kotlin 或 Android 应用离线查询 Linux 内核文件。KSE 返回查询结果和每个候选值的来源依据。

[下载 CLI](#cli) · [安装库](#安装) · [功能示例](#提取功能) · [文档](docs/README_ZH.md) · [路线图](docs/ROADMAP_ZH.md)

## CLI

| 运行平台 | 下载 | 环境要求 |
|---|---|---|
| macOS · Linux · Windows | [kse-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-1.1.0.zip) | Java 17+ |
| Android shell | [kse-android-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-android-1.1.0.zip) | Android 12+ (API 31+) · ADB |

[用一行符号表完成第一次查询](docs/guides/cli_ZH.md)。两个 ZIP 均包含启动脚本和依赖，解压即可使用，无需 Gradle。

## 安装

推荐使用 [Maven Central](docs/guides/installation_ZH.md)，无需登录。
也可以[配置 GitHub Packages](docs/guides/installation_ZH.md#github-packages)，使用有 `read:packages` 权限的令牌下载。
两个仓库使用相同的依赖坐标。

在模块的 `build.gradle.kts` 中，按目标平台选择一个依赖。

**JVM · Java 17 或更高版本**

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
```

**Android · 编译 SDK 37 或更高版本**（示例的最低 SDK 为 31）

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:1.1.0")
}
```

Android 制品会自动引入同版本的核心库。JVM 与 Android 共用 Java SLEIGH 后端，无需另装原生库。
更多仓库配置见[安装指南](docs/guides/installation_ZH.md)，依赖版本请使用上面的 `1.1.0`。

## 快速上手

下面的 Java 示例从一行符号表读取地址，运行后输出 `0x1020`。

添加上面的依赖后，将以下代码保存为 `src/main/java/QuickStart.java`，运行 `QuickStart.main`。
无需复制示例辅助类。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public class QuickStart {
    public static void main(String[] args) {
        var bytes = "0000000000001020 T example_start\n".getBytes(StandardCharsets.US_ASCII);
        var source = KernelSource.systemMap(ByteBuffer.wrap(bytes));
        var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
        var result = KernelExtractors.extract(source, query).result(query);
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

先检查 `usable()` 再读取候选值；没有可用值时保留状态和尝试原因。此处数组由本方法创建且不会修改，
`ByteBuffer.wrap` 可直接借用它。输入只需保持稳定到同步调用返回，详见[输入释放时机](docs/reference/inputs_ZH.md#何时可以修改或释放输入)。

[完整 Java 程序](docs/tutorials/first-symbol_ZH.md) ·
[Android 应用](docs/tutorials/android_ZH.md) ·
[使用自己的 boot.img](docs/tutorials/extraction_ZH.md#使用自己的文件)

## 提取功能

| 提取能力 | 典型输入 | 查询与示例 |
|---|---|---|
| Symbol | `System.map` | [查询地址、相对偏移和相邻符号](docs/tutorials/extraction_ZH.md#符号) |
| BTF | 原始 BTF 表 | [读取类型大小、成员偏移、布局和枚举值](docs/tutorials/extraction_ZH.md#btf-类型) |
| Code | ARM64 Image 或含该镜像的 `boot.img` | [判断函数是否返回指定常量](docs/tutorials/extraction_ZH.md#code) |
| StaticData | 启动镜像和配套的符号表 | [解码初始化对象](docs/tutorials/extraction_ZH.md#初始化数据) |
| DeviceTree | DTB | [读取节点、属性和内存范围](docs/tutorials/extraction_ZH.md#设备树) |
| PhysicalLayout | 含固件内存映射表的 DTB | [按名称读取物理内存区域](docs/tutorials/extraction_ZH.md#物理布局) |

同步 `extract` 等待结果；[异步 `extractAsync`](docs/guides/async-extraction_ZH.md) 返回任务。两者都可由库并行处理独立来源。
使用 `Path` 时，库打开和关闭读取通道；应用负责选择输入、保持内容稳定，以及处理结果和输出格式。

## 更多示例

在仓库根目录使用 JDK 21 运行[独立 Java 示例](samples/first-symbol/java)。最后一条命令会运行[六种提取能力的示例](docs/tutorials/extraction_ZH.md)和流式扫描。

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
./gradlew -q -p samples/first-symbol/java run --args=all
```

[文档首页](docs/README_ZH.md) · [API 参考](docs/reference/api_ZH.md) ·
[版本说明](docs/release-notes/1.1.0_ZH.md) · [贡献指南](CONTRIBUTING_ZH.md) ·
[Apache 2.0 许可证](LICENSE)
