# Look up a symbol on Android

**English** · [简体中文](android_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Use the [Android dependency](../guides/installation.md). This
example reads a small app asset and displays a static address. It needs no
device kernel access or storage permission.

## Android compatibility

The published 0.1.0 sample uses Java 17, `compileSdk = 37` and `minSdk = 31`. The AAR
requires `minCompileSdk = 37`. Its generated manifest declares a minimum
of 1, so the manifest alone cannot tell you which Java APIs the app needs.

Use API 31 or later for this setup. The sample's compiled DEX calls
`List.copyOf`, `Set.copyOf` and `Map.copyOf`, available on Android from API 31.
Running on earlier versions would require separate compatibility checks.
Published 0.1.0 ships no ABI-specific native code. The sample can target a
device or emulator regardless of the architecture of the kernel file.

The unreleased source AAR now declares `minSdk = 31` and includes arm64-v8a SLEIGH native code. Code uses the same core `KernelExtractors.withCodeRules(...)` entry point. This does not change the Maven Central 0.1.0 sample below; see the [Code guide](../guides/code-rules.md).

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
