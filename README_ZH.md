# Kernel Symbol Extractor

[English](README.md) · **简体中文**

在 Java 或 Android 应用中，从内核文件读取符号、BTF 类型、初始化对象、设备树和固件声明的内存区域。
应用提供输入字节即可，无需连接运行中的设备或编译内核。

## 安装

推荐使用 [Maven Central](docs/guides/installation_ZH.md)，无需登录。
也可以[配置 GitHub Packages](docs/guides/installation_ZH.md#github-packages)，使用有 `read:packages` 权限的令牌下载。
两个仓库使用相同的依赖坐标。

在模块的 `build.gradle.kts` 中，按目标平台选择一个依赖。

**JVM · Java 17 或更高版本**

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
```

**Android · 编译 SDK 37 或更高版本**（示例的最低 SDK 为 31）

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:0.1.0")
}
```

Android 制品会自动引入核心库。仓库配置、Maven XML 写法和平台要求见
[Gradle 与 Maven 安装指南](docs/guides/installation_ZH.md)。
0.1.0 不包含原生库，也不提供指令分析功能。

## 运行第一次查询

使用 JDK 21，在仓库根目录运行独立的 Java 示例。它会下载已发布的库，
从只有两行的 [System.map](samples/first-symbol/shared/System.map) 读出并打印 `0x1020`。

```sh
./gradlew -q -p samples/first-symbol/java run
```

要查询其他符号，传入文件路径和符号名即可。相对路径以 `samples/first-symbol/java` 为基准。
使用自己的文件时，可以直接传绝对路径。

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
```

### 在自己的应用中调用 API

把 [FirstSymbol.java](samples/first-symbol/common/example/FirstSymbol.java) 复制到
`src/main/java/example/`。这个示例辅助类负责适配输入字节和解释不可用的结果，Maven 依赖中不包含它。
将以下代码保存为 `src/main/java/QuickStart.java`，运行 `QuickStart.main`。

```java
import example.FirstSymbol;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.charset.StandardCharsets;

public class QuickStart {
    public static void main(String[] args) {
        var bytes = "0000000000001020 T example_start\n".getBytes(StandardCharsets.US_ASCII);
        var source = KernelSource.systemMap(FirstSymbol.snapshot(bytes));
        var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
        var result = KernelExtractors.extract(source, query).result(query);
        if (result.usable()) {
            var address = result.candidates().get(0).value().value();
            System.out.println("0x" + Long.toUnsignedString(address.toBits(), 16));
        } else {
            System.out.println(FirstSymbol.explain(result));
        }
    }
}
```

[完整 Java 程序](docs/tutorials/first-symbol_ZH.md) ·
[Android 应用](docs/tutorials/android_ZH.md) ·
[使用自己的 boot.img](docs/tutorials/extraction_ZH.md#使用自己的文件)

## 试用全部提取功能

```sh
./gradlew -q -p samples/first-symbol/java run --args=all
```

| 输入 | 示例 |
|---|---|
| System.map | [查找符号地址、相对偏移和相邻符号](docs/tutorials/extraction_ZH.md#符号) |
| 原始 BTF | [读取类型大小、成员偏移、结构体布局和枚举值](docs/tutorials/extraction_ZH.md#btf-类型) |
| 启动镜像和配套的符号表 | [解码初始化对象](docs/tutorials/extraction_ZH.md#初始化数据) |
| 设备树 | [读取节点、属性和内存范围](docs/tutorials/extraction_ZH.md#设备树) |
| 设备树中的固件 MemoryMap | [按名称读取物理内存区域](docs/tutorials/extraction_ZH.md#物理布局) |

库会阻塞调用线程。使用候选值前，请[逐项检查查询结果](docs/guides/reading-results_ZH.md)。
线程调度、文件访问和输出格式由应用负责。

[文档首页](docs/README_ZH.md) · [API 参考](docs/reference/api_ZH.md) ·
[版本说明](docs/release-notes/0.1.0_ZH.md) · [贡献指南](CONTRIBUTING_ZH.md) ·
[Apache 2.0 许可证](LICENSE)
