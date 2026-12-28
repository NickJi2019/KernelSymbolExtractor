# 在 Android 上查询符号

[English](android.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

使用 [Android 依赖项](../guides/installation_ZH.md)。此示例读取一个小型应用资源，并显示一个静态地址。它不需要访问设备内核，也不需要存储权限。

## Android 兼容性

示例使用 KSE 1.0.0、Java 17、`compileSdk = 37` 和 `minSdk = 31`。Android AAR 自动引入同版本的核心库。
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

## 在界面中显示进度

以下示例仅适用于[当前源码的异步接口](../guides/async-extraction_ZH.md)。上面的 1.0.0 应用继续使用同步查询。

在 Activity 文件顶部添加这些导入。

```java
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.concurrent.Executor;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
```

把下面的字段和方法放入 Activity。从主线程调用 `startLookup`，传入上文已在后台创建的
`FirstSymbol.snapshot(...)`、水平进度条、结果标签、取消按钮和应用管理的后台执行器。
使用支持确定进度的水平样式 `?android:attr/progressBarStyleHorizontal`。

```java
private ExtractionTask current;

void startLookup(ArtifactSource map, ProgressBar bar, TextView label,
                 Button cancel, Executor worker) {
    leaveLookup();
    var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
    bar.setVisibility(View.VISIBLE);
    bar.setMax(100);
    bar.setIndeterminate(true);
    label.setText("Starting");
    cancel.setEnabled(false);
    try {
        current = KernelExtractors.extractAsync(KernelSource.systemMap(map), query);
    } catch (ModelConstructionException | KernelExtractionException
             | KernelExtractionCancelledException startup) {
        bar.setVisibility(View.GONE);
        label.setText("Could not start lookup");
        return;
    }

    var task = current;
    cancel.setOnClickListener(v -> {
        if (current == task) task.cancel();
    });
    bar.postOnAnimation(new Runnable() {
        public void run() {
            if (current != task) return;
            var p = task.progress();
            if (p.state() != ExtractionState.RUNNING) {
                cancel.setEnabled(false);
                bar.setVisibility(View.GONE);
                label.setText(p.state().name());
                return;
            }
            cancel.setEnabled(!p.cancellationRequested());
            bar.setIndeterminate(p.totalUnits().isEmpty());
            if (p.totalUnits().isPresent()) {
                double ratio = (double) p.completedUnits() / p.totalUnits().getAsLong();
                bar.setProgress(Math.min(99, (int) (ratio * 100)));
            }
            label.setText(p.cancellationRequested() ? "Cancelling" : p.stage().name());
            bar.postOnAnimation(this);
        }
    });

    worker.execute(() -> {
        String message;
        try {
            var result = task.await().result(query);
            message = result.usable()
                    ? "0x" + Long.toUnsignedString(
                            result.candidates().get(0).value().value().toBits(), 16)
                    : result.state().name();
        } catch (KernelExtractionCancelledException cancelled) {
            message = "Cancelled";
        } catch (KernelExtractionException failure) {
            message = failure.terminalKind().name();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            task.cancel();
            message = "Wait interrupted";
        }
        String answer = message;
        runOnUiThread(() -> {
            if (current != task) return;
            current = null;
            cancel.setEnabled(false);
            bar.setVisibility(View.GONE);
            label.setText(answer);
        });
    });
}

void leaveLookup() {
    if (current != null) current.cancel();
    current = null;
}
```

在 `onDestroy()` 中调用 `leaveLookup()`。如果切换页面时就要停止查询，可更早调用。
只有主线程访问 `current`。切换任务后，旧的刷新回调和结果都会被忽略。
小文件可能直接显示 `0x1020`，看不到中间进度。本例的快照独立持有字节。
若改用打开的文件，请遵守[输入释放时机](../guides/async-extraction_ZH.md#何时释放输入资源)。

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

### 在后台线程运行 Code 示例

在示例应用的后台任务中调用 [`Examples.code()`](extraction_ZH.md#code)，即可在 Logcat 中看到 `sample_answer.returns_42 = true`。函数和符号表均在内存中构造，无需额外资源文件。应用启动时仍默认显示第一次符号查询的结果。
