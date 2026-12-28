# 在 Android 上查询符号

[English](android.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

使用 [Android 依赖项](../guides/installation_ZH.md)。此示例读取一个小型应用资源，并显示一个静态地址。它不需要访问设备内核，也不需要存储权限。

## Android 兼容性

示例使用 KSE 1.1.0、Java 17、`compileSdk = 37` 和 `minSdk = 31`。Android AAR 自动引入同版本的核心库。
JVM 和 Android 共用 Java SLEIGH 后端。ARM64 指的是输入镜像的指令集，运行示例的设备或模拟器无需使用 ARM64 处理器。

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
2. 在 Activity 中添加以下导入。无需复制输入适配器或查询辅助类。

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.ByteBuffer;
```

将下面的方法添加到 Activity，传入应用管理的后台执行器和文本视图；视图创建后调用一次。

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
            var bytes = ByteBuffer.wrap(out.toByteArray());
            var source = KernelSource.systemMap(bytes);
            var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
            var result = KernelExtractors.extract(source, query).result(query);
            String answer = result.usable()
                    ? "0x" + Long.toUnsignedString(result.candidates().get(0).value().value().toBits(), 16)
                    : result.state() + " complete=" + result.complete();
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

视图应显示 `0x1020`。在带有导航功能的应用中，建议通过能感知界面生命周期的状态对象传递结果，以免请求结束时更新已销毁的视图。这里的 `toByteArray()` 已生成独立数组，直接包装即可；不再 clone。同步调用返回后即可释放本次输入引用。大型镜像文件可用 `KernelSource.arm64Image(file.toPath())` 按需读取。

## 在界面中显示进度

本节使用[自 1.1.0 起可用的异步接口](../guides/async-extraction_ZH.md)。上面的应用使用同步查询。

将 [LookupUi.java](../../samples/first-symbol/async/android/example/LookupUi.java) 放在应用的 `example` 包中。
在 Activity 中导入 `example.LookupUi`，声明字段 `private LookupUi lookup;`。
准备一个水平进度条 `bar`、结果文本 `label`、取消按钮 `cancel` 和应用管理的后台执行器 `worker`。

在后台按上文方式读取资源并用 `ByteBuffer.wrap` 包装，将得到的缓冲区作为 `map` 传入主线程。输入须保持有效且不变直到任务终态。在主线程绑定一次视图。

```java
lookup = new LookupUi(bar, label, cancel, worker);
lookup.start(KernelSource.systemMap(map));
```

再次查询时调用同一实例的 `lookup.start(KernelSource.systemMap(nextMap))`，新输入保持稳定到对应任务终态；不同任务可以读取同一份稳定内容。
离开页面时在主线程调用 `lookup.stop()`。若在 `onDestroy()` 中清理且视图可能尚未绑定，请先检查 `lookup != null`。

### 界面如何更新

- 准备时显示不确定进度。示例每 100 毫秒读取一次快照，只有 `revision()` 改变才更新视图。可按应用的刷新节奏调整间隔。
- 取消按钮只操作当前任务。开始下一次查询或离开页面会移除刷新回调、请求取消并忽略迟到的结果。
- 发现任务结束后停止刷新，再交给 `worker` 调用 `await()` 并读取报告。提取期间不占用应用的线程等待。只有当前任务的结果才能更新标签。

小文件可能直接显示 `0x1020`。若改用打开的文件，请[保留输入直到任务结束](../guides/async-extraction_ZH.md#何时释放输入资源)。

## 应该调用哪个 API？

共用的查询功能会调用核心库中的 `KernelExtractors.extract`。Android 封装提供 `AndroidKernelExtractors.analyzer()` 和 `AndroidKernelExtractors.scanDeviceTree(...)`，用于分析已准备的资源和设备树扫描。这里没有 `AndroidKernelExtractors.extract` 重载。

## 复用其他查询

将 [types.btf](../../samples/first-symbol/shared/types.btf) 放进 `app/src/main/assets/`，在后台方法中用它替换 `System.map`。
保留 `bytes` 赋值，将后面的来源、查询和视图更新替换为：

```java
var query = FactQuery.typeSize("sample");
var source = KernelSource.rawBtf(bytes,
        io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget.AARCH64_LE);
var result = KernelExtractors.extract(source, query).result(query);
String answer = result.usable()
        ? result.candidates().get(0).value().value().toUnsignedString() + " bytes"
        : result.state() + " complete=" + result.complete();
view.post(() -> view.setText(answer));
```

预期显示 `8 bytes`。其他查询见[提取示例](extraction_ZH.md)，每项结果都先判断 `usable()`。

接下来，[阅读候选值和冲突](../guides/reading-results_ZH.md)。

### 在后台线程运行 Code 示例

在示例应用的后台任务中调用 [`Examples.code()`](extraction_ZH.md#code)，即可在 Logcat 中看到 `sample_answer.returns_42 = true`。函数和符号表均在内存中构造，无需额外资源文件。应用启动时仍默认显示第一次符号查询的结果。
