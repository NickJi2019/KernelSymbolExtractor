# Kernel Symbol Extractor

Look up Linux kernel symbols, inspect BTF types and read device trees from Java,
Kotlin or Android. KSE reads the bytes you supply. You can start with a saved
text file, without a running device or a kernel build.

**First release preview.** This guide covers the planned non-Code 0.1.0 API.
The examples use local builds. Central availability has not been confirmed.

## Consumer requirements

Use Java 17 or newer. Choose one dependency in your module's Gradle Kotlin
build file. The examples assume you have staged the snapshot locally. From the KSE
checkout, run `./gradlew publishAllPublicationsToStagingRepository` to
generate the repository under `build/staging-deploy`.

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
    System.out.println(address.value().toUnsignedString());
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
| An Image and matching layout and symbol information | Initialized data | [Supply a mapping](docs/guides/prepared-resources.md#supply-initialized-object-mappings) |
| DTB, DTBO, vendor_boot or ELF containing FDT | Nodes and properties | [Select a tree](docs/guides/prepared-resources.md#prepare-and-scan-device-trees) |
| A selected firmware tree | A named memory region | [Physical layout](docs/reference/physical-layout.md) |

## Prepared resources

Use direct extraction for a single request. If you need several passes over
the same input, [prepare the resource once](docs/guides/prepared-resources.md).
Keep its owner open until the last scan finishes.

[Documentation](docs/README.md) · [Release notes](docs/release-notes/unreleased-0.x.md) · [Apache 2.0](LICENSE)
