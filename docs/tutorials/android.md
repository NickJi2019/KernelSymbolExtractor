# Look up a symbol on Android

**English** · [简体中文](android_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Use the [Android dependency](../guides/installation.md). This
example reads a small app asset and displays a static address. It needs no
device kernel access or storage permission.

## Android compatibility

The sample uses KSE 1.0.0, Java 17, `compileSdk = 37` and `minSdk = 31`. The Android AAR brings in the matching engine.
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
2. Copy [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java)
   into the app's Java source directory under `example/`. Import `example.FirstSymbol`
   in the activity.
3. Add this method to the activity. Pass an application-managed background
   executor and a text view. Invoke it once after the view is created.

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

The view should display `0x1020`. In an app with navigation, deliver the
result through the screen's lifecycle-aware state holder so a finished
request cannot update an obsolete view. For large images, use a stable
random-access source instead of this in-memory adapter.

## Show progress in the UI

This example requires the [async API in the current source](../guides/async-extraction.md).
The 1.0.0 app above continues to use blocking extraction.

Add these imports at the top of the activity file.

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

Add the following field and methods to the activity. Call `startLookup` on the main thread
with the `FirstSymbol.snapshot(...)` prepared in the background above, a horizontal bar,
a label, a cancel button and an application-managed background executor. Use
`?android:attr/progressBarStyleHorizontal` so the bar supports determinate progress.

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

Call `leaveLookup()` in `onDestroy()`, or earlier to stop work when navigating away.
Only the main thread accesses `current`. After a new lookup starts, callbacks and results
from earlier tasks are ignored. For small files you may see `0x1020` immediately.
This example uses a snapshot that owns its bytes. For open files, see
[when to release inputs](../guides/async-extraction.md#when-to-release-inputs).

## Which API should I call?

The shared lookup calls `KernelExtractors.extract` from the engine. The
Android facade exposes `AndroidKernelExtractors.analyzer()` and
`AndroidKernelExtractors.scanDeviceTree(...)` for prepared analysis and
tree scans. There is no `AndroidKernelExtractors.extract` overload.

## Reuse the other queries

The JVM and Android examples compile the same
[Examples.java](../../samples/first-symbol/common/example/Examples.java)
and [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java).
The app launches the symbol lookup. To try the [BTF example](extraction.md#btf-types)
instead, copy `Examples.java` into the same `example` package, import
`example.Examples` and add [types.btf](../../samples/first-symbol/shared/types.btf)
to `app/src/main/assets/`. In the worker above, open `types.btf` in place of
`System.map`, keep the `source` assignment and replace the lookup and view
update with the following call.

```java
Examples.types(source,
        io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget.AARCH64_LE,
        "sample", "counter", "Mode", "ACTIVE");
```

The shared methods print results to standard output, visible in Logcat.
Expect `sizeof(sample) = 8` and `counter offset = 4` among the lines.
Use the report directly to render values in your own UI. For the other
queries, pass the corresponding `ArtifactSource` objects on the worker.
The desktop launcher and its file paths are JVM-only. The shared code
avoids `Path.of` and `Stream.toList` on the API 31 sample baseline.

Next, [read candidates and conflicts](../guides/reading-results.md).

### Run the Code example on a worker thread

Call [`Examples.code()`](extraction.md#code) in the sample's worker task to see `sample_answer.returns_42 = true` in Logcat. The method builds the function and symbol map in memory, so no extra assets are needed. The app still displays the first symbol lookup on launch.
