# Kernel Symbol Extractor

Look up Linux kernel symbols, inspect BTF types and read device trees from Java,
Kotlin or Android. KSE reads the bytes you supply. You can start with a saved
text file, without a running device or a kernel build.

**Development snapshot.** This checkout still contains the experimental Code
API and native decoder modules. The planned 0.1.0 release excludes those
features. The instructions below use a local snapshot. They do not assume
that a release is available on Maven Central.

## Consumer requirements

Use Java 17 or newer. If you have a staged repository, skip the source build.
Otherwise, from the KSE checkout with JDK 21 and Android SDK 37 configured,
stage only the main library for the Java tutorial.

```sh
./gradlew :engine:publishAllPublicationsToStagingRepository
```

For Android, also stage `:android:publishAllPublicationsToStagingRepository`
with NDK 30.0.16248370 and CMake 3.22.1 installed. The [full build](CONTRIBUTING.md) also
builds a macOS arm64 decoder. Java consumers can skip that step.

Add the following dependency in your application's `build.gradle.kts`.

```kotlin
dependencies {
    // Java or Kotlin/JVM
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0-SNAPSHOT")
}
```

Android apps can use `io.github.nickji2019:kernel-symbol-extractor-android:0.1.0-SNAPSHOT`
instead. It brings in the main library. Set Java compatibility to 17,
`compileSdk` to 37 or newer and `minSdk` to at least 31.

For a local snapshot, add the staging directory to the repositories in
`settings.gradle.kts`. Replace the example path with your local repository
containing the staged artifacts.

```kotlin
dependencyResolutionManagement {
    repositories {
        maven { url = uri("/path/to/KernelSymbolExtractor/build/staging-deploy") }
        google()
        mavenCentral()
    }
}
```

## Try the included examples

After staging the corresponding artifacts, run these from the checkout.

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

The Java example prints `0x1020`. The Android command builds a debug APK.
[Install and open the sample](docs/tutorials/android.md#run-the-bundled-app)
to see the same result.

## Direct extraction

[Run the Java example](docs/tutorials/first-symbol.md) to look up a symbol
in a two-line System.map file. It includes the input adapter, imports,
sample bytes and expected output. [Use the same example on Android](docs/tutorials/android.md).

Once you have an `ArtifactSource`, keep the query object to retrieve its result.

```java
var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
var result = report.result(query);
if (result.usable()) {
    var address = result.candidates().get(0).value();
    System.out.println("0x" + Long.toUnsignedString(address.value().toBits(), 16));
} else {
    System.out.println(result.state());
}
```

Extraction blocks the calling thread. Each query has its own result.
A candidate may be present even when the answer is incomplete or disputed.
[Read a report](docs/guides/reading-results.md) before choosing a value.

## What can I read?

| I have | I want | Start with |
|---|---|---|
| System.map or saved kallsyms | Symbol addresses | [Choose an address space](docs/reference/inputs.md#symbol-text) |
| A BTF snapshot | Type sizes, member offsets or layouts | [Query several facts](docs/guides/reading-results.md#query-several-facts) |
| boot.img, an ARM64 Image or ELF vmlinux | Embedded symbols or BTF, when present | [Image contents](docs/reference/inputs.md#kernel-images) |
| An Image and matching layout and symbol information | Initialized data | [Supply a mapping](docs/guides/initialized-data.md) |
| DTB, DTBO, vendor_boot or ELF containing FDT | Nodes and properties | [Select a tree](docs/guides/device-trees.md) |
| A selected firmware tree | A named memory region | [Physical layout](docs/reference/physical-layout.md) |

## Prepared resources

Use direct extraction for a single request. If you need several passes over
the same input, [prepare the resource once](docs/guides/prepared-resources.md).
Keep its owner open until the last scan finishes.

[Documentation](docs/README.md) · [Release notes](docs/release-notes/unreleased-0.x.md) · [Apache 2.0](LICENSE)
