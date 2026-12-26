# 在 Android 上查询符号

[English](android.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

使用 [Android 依赖项](../guides/installation_ZH.md)。此示例读取一个小型应用资源，并显示一个静态地址。它不需要访问设备内核，也不需要存储权限。

## Android 兼容性

本教程的已发布 0.1.0 示例使用 Java 17、`compileSdk = 37` 和 `minSdk = 31`。该版 AAR
要求 `minCompileSdk = 37`。它生成的清单声明最低版本为 1，因此仅凭清单无法判断应用需要哪些 Java API。

采用此配置时，请使用 API 31 或更高版本。示例编译后的 DEX 会调用 `List.copyOf`、`Set.copyOf` 和 `Map.copyOf`。这些方法从 Android API 31 起可用。若要在更早的版本上运行，还需单独检查兼容性。
已发布的 0.1.0 不包含特定 ABI 的原生代码。可以选择任意符合版本要求的设备或模拟器运行示例，与内核文件的架构无关。

当前未发布源码的 Android AAR 已明确声明 `minSdk = 31`，并加入 arm64-v8a SLEIGH native；Code 使用同一核心 `KernelExtractors.withCodeRules(...)` 入口。该变化不改变下面从 Maven Central 获取的 0.1.0 示例，详见[Code 指南](../guides/code-rules_ZH.md)。

## 运行附带的应用

安装 JDK 21 和 Android SDK Platform 37 后，从仓库根目录构建[示例应用](../../samples/first-symbol/android)。它会从 Maven Central 解析 Android AAR 及其核心库依赖。

```sh
./gradlew -p samples/first-symbol/android assembleDebug
```

连接一台 API 31 或更高版本的 Android 设备或模拟器后，运行
`./gradlew -p samples/first-symbol/android installDebug`，然后打开 **First Symbol**。
界面应显示 `0x1020`。此示例与 Java 示例共用[查询类](../../samples/first-symbol/common/example/FirstSymbol.java)
和[输入文件](../../samples/first-symbol/shared/System.map)。

## 将查询功能加入现有 Activity

1. 将 [System.map](../../samples/first-symbol/shared/System.map) 复制到
   `app/src/main/assets/`。
2. 将 [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java)
   复制到应用的 Java 源代码目录下的 `example/` 中。在 Activity 里导入 `example.FirstSymbol`。
3. 将下面的方法添加到 Activity。传入由应用管理的后台执行器和一个文本视图。视图创建后调用此方法一次。

```java
void showSymbol(java.util.concurrent.Executor worker, android.widget.TextView view) {
    var assets = getApplicationContext().getAssets();
    worker.execute(() -> {
        try (var in = assets.open("System.map");
             var out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            var source = FirstSymbol.snapshot(out.toByteArray());
            String answer = FirstSymbol.lookup(source, "example_start");
            view.post(() -> view.setText(answer));
        } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException cancelled) {
        } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException error) {
            view.post(() -> view.setText("Symbol analysis failed"));
        } catch (java.io.IOException error) {
            view.post(() -> view.setText("Cannot read System.map"));
        }
    });
}
```

视图应显示 `0x1020`。在带有导航功能的应用中，建议通过能感知界面生命周期的状态对象传递结果，以免请求结束时更新已销毁的视图。对于大型镜像，请使用稳定的随机访问来源，而不是这个内存适配器。

## 应该调用哪个 API？

共用的查询功能会调用核心库中的 `KernelExtractors.extract`。Android 封装提供 `AndroidKernelExtractors.analyzer()` 和 `AndroidKernelExtractors.scanDeviceTree(...)`，用于分析已准备的资源和设备树扫描。这里没有 `AndroidKernelExtractors.extract` 重载。

## 复用其他查询

JVM 和 Android 示例编译的是同一份
[Examples.java](../../samples/first-symbol/common/example/Examples.java)
和 [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java)。
应用启动后会执行符号查询。若要尝试 [BTF 示例](extraction_ZH.md#btf-类型)，请将 `Examples.java` 复制到同一个 `example` 包，导入
`example.Examples`，并将 [types.btf](../../samples/first-symbol/shared/types.btf)
加入 `app/src/main/assets/`。在上面的后台任务中，将 `System.map` 换成 `types.btf`，保留 `source` 赋值，并将查询和视图更新替换为以下调用。

```java
Examples.types(source,
        io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget.AARCH64_LE,
        "sample", "counter", "Mode", "ACTIVE");
```

共用方法会将结果输出到标准输出，可在 Logcat 中查看。输出行中应包含 `sizeof(sample) = 8` 和 `counter offset = 4`。可直接使用报告在自己的界面中显示数值。对于其他查询，在后台任务中传入相应的 `ArtifactSource` 对象。桌面启动器及其文件路径仅适用于 JVM。共用代码在 API 31 示例基线上避免使用 `Path.of` 和 `Stream.toList`。

接下来，[阅读候选值和冲突](../guides/reading-results_ZH.md)。
