# Kernel Symbol Extractor

**English** · [简体中文](README_ZH.md) · [v1.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v1.1.0)

Query Linux kernel files from a terminal or a Java, Kotlin or Android application. KSE reads local files offline and returns values with their supporting evidence.

[CLI downloads](#cli) · [Library installation](#install) · [Examples](#capabilities) · [Documentation](docs/README.md) · [Roadmap](docs/ROADMAP.md)

## CLI

| Run on | Download | Requirements |
|---|---|---|
| macOS · Linux · Windows | [kse-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-1.1.0.zip) | Java 17+ |
| Android shell | [kse-android-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-android-1.1.0.zip) | Android 12+ (API 31+) · ADB |

[Run your first query](docs/guides/cli.md) with a one-line symbol map. Both ZIPs include a launcher and dependencies. No Gradle build is required.

## Install

Use [Maven Central](docs/guides/installation.md) without credentials, or
[set up GitHub Packages](docs/guides/installation.md#github-packages)
with a token that has `read:packages` access. Both registries use the same coordinates.

Choose one dependency in your module's `build.gradle.kts`.

**JVM · Java 17 or later**

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
```

**Android · compile SDK 37 or later** (the sample uses min SDK 31)

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:1.1.0")
}
```

The Android artifact pulls in the matching engine. JVM and Android share the Java SLEIGH backend and require no native installation.
See the [installation guide](docs/guides/installation.md) for repository settings and use version `1.1.0` as shown above.

## Quick start

This Java example reads an address from a one-line symbol map and prints `0x1020`.

After adding the dependency above, save this as `src/main/java/QuickStart.java`
and run `QuickStart.main`. No sample helper class is required.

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

Check `usable()` before reading a candidate; otherwise retain the state and attempt reasons.
This method creates the array and never modifies it, so `ByteBuffer.wrap` can borrow it directly.
Keep it stable until the synchronous call returns; see [input release timing](docs/reference/inputs.md#when-can-i-change-or-release-inputs).

[Complete Java program](docs/tutorials/first-symbol.md) ·
[Android app](docs/tutorials/android.md) ·
[Use your own boot.img](docs/tutorials/extraction.md#try-your-own-file)

## Capabilities

| Capability | Typical input | Query and example |
|---|---|---|
| Symbol | `System.map` | [Find an address, a relative offset and a nearby symbol](docs/tutorials/extraction.md#symbols) |
| BTF | Raw BTF table | [Read a size, member offset, layout and enum](docs/tutorials/extraction.md#btf-types) |
| Code | ARM64 Image or a `boot.img` containing one | [Check whether a function returns a constant](docs/tutorials/extraction.md#code) |
| StaticData | Boot image and matching symbol map | [Decode an initialized object](docs/tutorials/extraction.md#initialized-data) |
| DeviceTree | DTB | [Read a node, properties and memory ranges](docs/tutorials/extraction.md#device-tree) |
| PhysicalLayout | DTB with a firmware memory map | [Read a named physical region](docs/tutorials/extraction.md#physical-layout) |

Synchronous `extract` waits for the result; [asynchronous `extractAsync`](docs/guides/async-extraction.md) returns a task. Both can process independent sources concurrently.
For `Path` inputs, the library opens and closes read channels. Applications select inputs, keep their contents stable, and handle results and output formatting.

## More examples

Run the [standalone Java sample](samples/first-symbol/java) from the repository root with JDK 21. The last command runs [all six providers](docs/tutorials/extraction.md) and streaming scans.

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
./gradlew -q -p samples/first-symbol/java run --args=all
```

[Documentation](docs/README.md) · [API reference](docs/reference/api.md) ·
[Release notes](docs/release-notes/1.1.0.md) · [Contributing](CONTRIBUTING.md) ·
[Apache 2.0](LICENSE)
