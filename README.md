# Kernel Symbol Extractor

**English** · [简体中文](README_ZH.md)

Read symbols, BTF types, initialized objects, device trees and firmware memory
regions from kernel files in Java or Android. You supply the bytes. No running
device or kernel build is required.

## Install

Use [Maven Central](docs/guides/installation.md) without credentials, or
[set up GitHub Packages](docs/guides/installation.md#github-packages)
with a token that has `read:packages` access. Both registries use the same coordinates.

Choose one dependency in your module's `build.gradle.kts`.

**JVM · Java 17 or later**

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
```

**Android · compile SDK 37 or later** (the sample uses min SDK 31)

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:0.1.0")
}
```

The Android artifact brings in the engine automatically.
See [Gradle and Maven setup](docs/guides/installation.md) for repository
settings, Maven XML and platform requirements. Version 0.1.0 ships no native
libraries and does not perform instruction analysis.

## Run a first query

From a checkout with JDK 21, run the standalone Java sample. It resolves the
published library and prints `0x1020` from a two-line [System.map](samples/first-symbol/shared/System.map).

```sh
./gradlew -q -p samples/first-symbol/java run
```

To try a different symbol, pass a file and name to the sample. Relative paths
start in `samples/first-symbol/java`. Use an absolute path for your own file.

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
```

### Use the API in your application

Copy [FirstSymbol.java](samples/first-symbol/common/example/FirstSymbol.java)
to `src/main/java/example/`. This sample helper supplies the byte adapter
and formats missing results. It is separate from the Maven dependency.
Save the following as `src/main/java/QuickStart.java` and run `QuickStart.main`.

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

[Complete Java program](docs/tutorials/first-symbol.md) ·
[Android app](docs/tutorials/android.md) ·
[Use your own boot.img](docs/tutorials/extraction.md#try-your-own-file)

## Try every extraction capability

```sh
./gradlew -q -p samples/first-symbol/java run --args=all
```

| Input | Example |
|---|---|
| System.map | [Find an address, a relative offset and a nearby symbol](docs/tutorials/extraction.md#symbols) |
| Raw BTF | [Read a size, member offset, layout and enum](docs/tutorials/extraction.md#btf-types) |
| Boot image and matching symbol map | [Decode an initialized object](docs/tutorials/extraction.md#initialized-data) |
| Device tree | [Read a node, properties and memory ranges](docs/tutorials/extraction.md#device-tree) |
| Firmware MemoryMap in a device tree | [Read a named physical region](docs/tutorials/extraction.md#physical-layout) |

Calls block the calling thread. [Check each result](docs/guides/reading-results.md)
before using a candidate. Applications own scheduling, file access and output formatting.

[Documentation](docs/README.md) · [API reference](docs/reference/api.md) ·
[Release notes](docs/release-notes/0.1.0.md) · [Contributing](CONTRIBUTING.md) ·
[Apache 2.0](LICENSE)
