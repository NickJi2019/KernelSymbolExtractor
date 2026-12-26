# Look up a symbol on Android

Use the [Android dependency](../../README.md#installation). This
example reads a small app asset and displays a static address. It needs no
device kernel access or storage permission.

## Android compatibility

The sample uses Java 17, `compileSdk = 37` and `minSdk = 31`. The AAR
requires `minCompileSdk = 37`. Its generated manifest declares a minimum
of 1, so the manifest alone cannot tell you which Java APIs the app needs.

Use API 31 or later for this setup. The sample's compiled DEX calls
`List.copyOf`, `Set.copyOf` and `Map.copyOf`, available on Android from API 31.
Running on earlier versions would require separate compatibility checks.
The library ships no ABI-specific native code. The sample can target a
device or emulator regardless of the architecture of the kernel file.

## Run the bundled app

Install both the main and Android artifacts as described in the
[README](../../README.md#use-a-local-build). From the repository root, build
the [sample app](../../samples/first-symbol/android).

```sh
./gradlew -p samples/first-symbol/android assembleDebug
```

With one Android device or emulator (API 31 or later) connected, run
`./gradlew -p samples/first-symbol/android installDebug` and open **First Symbol**.
The activity should display `0x1020`. The example shares its
[lookup class](../../samples/first-symbol/common/example/FirstSymbol.java)
and [input](../../samples/first-symbol/shared/System.map) with the Java sample.

## Add the lookup to an existing activity

1. Copy the two lines from [the Java example](first-symbol.md) into
   `app/src/main/assets/System.map`.
2. Put `FirstSymbol.java` from that example in the same package as your
   activity. Add the package declaration. Copy just the methods
   `snapshot` and `lookup` with their enclosing class and imports. Omit
   `main`, `Files` and `Path`.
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
            return;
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
