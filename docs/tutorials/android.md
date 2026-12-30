# Look up a symbol on Android

**English** · [简体中文](android_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Use the [Android dependency](../guides/installation.md). This
example reads a small app asset and displays a static address. It needs no
device kernel access or storage permission.

## Android compatibility

The sample uses KSE 1.1.0, Java 17, `compileSdk = 37` and `minSdk = 31`. The Android AAR brings in the matching engine.
JVM and Android share the Java SLEIGH backend. ARM64 describes the input instructions, so the device or emulator can use a different CPU architecture.

## Run the bundled app

With JDK 21 and Android SDK Platform 37 installed, build the
[sample app](../../samples/first-symbol/android) from the repository root.
It resolves the Android AAR and its engine dependency from Maven Central.

```sh
./gradlew -p samples/first-symbol/android assembleDebug
```

With one Android device or emulator (API 31 or later) connected, run
`./gradlew -p samples/first-symbol/android installDebug` and open **First Symbol**.
The activity should display `0x1020`. The example shares its
[lookup class](../../samples/first-symbol/common/example/FirstSymbol.java)
and [input](../../samples/first-symbol/shared/System.map) with the Java sample.

## Add the lookup to an existing activity

1. Copy [System.map](../../samples/first-symbol/shared/System.map) into
   `app/src/main/assets/`.
2. Add these imports to the activity. No input adapter or lookup helper class is needed.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.ByteBuffer;
```

Add the method below to the activity. Pass an application-managed background executor and text view; invoke it once after the view is created.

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

The view should display `0x1020`. In an app with navigation, deliver the
result through the screen's lifecycle-aware state holder so a finished
request cannot update an obsolete view. Here `toByteArray()` already creates an independent array, so wrap it without cloning again.
The input references can be released after the synchronous call returns. For a large image file,
use `KernelSource.arm64Image(file.toPath())` to read on demand.

## Show progress in the UI

This section uses the [async API available since 1.1.0](../guides/async-extraction.md).
The app above uses blocking extraction.

Add [LookupUi.java](../../samples/first-symbol/async/android/example/LookupUi.java) to your app's
`example` package. Import `example.LookupUi` and declare `private LookupUi lookup;` in your activity.
Supply a horizontal progress bar `bar`, a text view `label`, a button `cancel` and an
application-managed background executor `worker`.

Read the asset on a worker and wrap it with `ByteBuffer.wrap` as above, then pass that buffer
to the main thread as `map`. Keep it valid and unchanged until the task becomes terminal. Bind the views once on the main thread.

```java
lookup = new LookupUi(bar, label, cancel, worker);
lookup.start(KernelSource.systemMap(map));
```

For another lookup, call `lookup.start(KernelSource.systemMap(nextMap))` on the same instance. Keep each input stable until its task ends; separate tasks may read the same stable contents.
Call `lookup.stop()` on the main thread when leaving the screen. If you do this in `onDestroy()`
and binding might not have happened yet, check `lookup != null` first.

### How the screen updates

- The bar starts in indeterminate mode. The example reads a snapshot every 100 ms and
  updates the views only when `revision()` changes. Adjust the interval to suit your UI.
- The cancel button acts on the current task. Starting over or leaving the screen removes
  the refresh callback, requests cancellation and discards late results.
- Once the task ends, the screen stops refreshing and sends `await()` and report processing
  to `worker`. The app keeps no thread waiting during extraction. Only the current task's
  result can update the label.

For small files you may see `0x1020` immediately. For open files,
[keep inputs available until the task ends](../guides/async-extraction.md#when-to-release-inputs).

## Which API should I call?

The shared lookup calls `KernelExtractors.extract` from the engine. The
Android facade exposes `AndroidKernelExtractors.analyzer()` and
`AndroidKernelExtractors.scanDeviceTree(...)` for prepared analysis and
tree scans. There is no `AndroidKernelExtractors.extract` overload.

## Reuse the other queries

Add [types.btf](../../samples/first-symbol/shared/types.btf) to `app/src/main/assets/` and open it instead of
`System.map` in the worker method. Keep the `bytes` assignment, then replace the source, query and view update with:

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

Expect `8 bytes`. See the [extraction examples](extraction.md) for other queries, checking `usable()` for each result.

Next, [read candidates and conflicts](../guides/reading-results.md).

### Run the Code example on a worker thread

Call [`Examples.code()`](extraction.md#code) in the sample's worker task to see `sample_answer.returns_42 = true` in Logcat. The method builds the function and symbol map in memory, so no extra assets are needed. The app still displays the first symbol lookup on launch.
