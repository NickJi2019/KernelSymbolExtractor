# Kernel Symbol Extractor

Kernel Symbol Extractor is a Java library for reading kernel symbols, BTF
types, initialized data, device trees, and physical layout from files and
metadata supplied by the application. It reads the bytes you provide and does
not require a running device or a kernel build.

The first release version is `0.1.0`. The repository contains two artifacts:

| Artifact       | Maven coordinate                                             | Use                                                                                                           |
|----------------|--------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------|
| Engine         | `io.github.nickji2019:kernel-symbol-extractor:0.1.0`         | Java API and Kotlin/JVM implementation for symbols, BTF, initialized data, device trees, and physical layout. |
| Android facade | `io.github.nickji2019:kernel-symbol-extractor-android:0.1.0` | Android-facing APIs; depends on the engine artifact.                                                          |

Both artifacts use the Apache License 2.0. This checkout does not establish
whether a release is available from a public Maven repository.

## Installation

| Task                      | Environment                                                       |
|---------------------------|-------------------------------------------------------------------|
| Use the engine on the JVM | Java 17 or later                                                  |
| Build the engine locally  | JDK 21. No Android SDK is needed for the engine publication task. |
| Build the Android library | JDK 21 and Android SDK Platform 37                                |
| Use the Android example   | Java 17 compatibility, `compileSdk` 37 or later and `minSdk` 31   |

The Android example uses API 31 as its baseline. The engine and facade
ship no native libraries. ARM64 describes the [input image](docs/reference/inputs.md#format-boundaries),
not the processor required to run the app. See [Android compatibility](docs/tutorials/android.md#android-compatibility).

### Use a local build

With JDK 21, install the engine in your local Maven repository:

```sh
./gradlew :engine:publishToMavenLocal
```

For Android, install both modules:

```sh
./gradlew :engine:publishToMavenLocal :android:publishToMavenLocal
```

These commands use Gradle's standard local Maven publication. They do not
upload artifacts to a remote repository. In a consumer's `settings.gradle.kts`,
add `mavenLocal()` before `mavenCentral()` while resolving the locally
installed coordinates.

```kotlin
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}
```

Use the main artifact in Java or Kotlin/JVM applications:

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
```

Android applications can use
`io.github.nickji2019:kernel-symbol-extractor-android:0.1.0` instead.
The facade brings in the engine transitively.

## Try the examples

After installing the corresponding local artifact, run the Java example or
build the Android sample:

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

The Java example prints `0x1020`. To install the Android sample on a device,
follow [the Android tutorial](docs/tutorials/android.md#run-the-bundled-app).

## Quick start

The [Java tutorial](docs/tutorials/first-symbol.md) shows how to supply the
`ArtifactSource source` used below. It includes a complete example
using a small System.map file. The same lookup runs in the
[Android tutorial](docs/tutorials/android.md).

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

Extraction blocks the calling thread. Each query has its own result. A
candidate can be present even when the answer is incomplete or disputed;
[read the report](docs/guides/reading-results.md) before choosing a value.

## What can I read?

| Input                                             | Information                            | Guide                                                                 |
|---------------------------------------------------|----------------------------------------|-----------------------------------------------------------------------|
| System.map or saved kallsyms                      | Symbol addresses                       | [Choose an address space](docs/reference/inputs.md#symbol-text)       |
| BTF snapshot                                      | Type sizes, member offsets, or layouts | [Inspect results](docs/guides/reading-results.md#query-several-facts) |
| boot.img, ARM64 Image, or ELF vmlinux             | Embedded symbols or BTF, when present  | [Image contents](docs/reference/inputs.md#kernel-images)              |
| Image with matching layout and symbol information | Initialized data                       | [Supply a mapping](docs/guides/initialized-data.md)                   |
| DTB, DTBO, vendor_boot, or ELF containing FDT     | Nodes and properties                   | [Select a tree](docs/guides/device-trees.md)                          |
| Selected firmware tree                            | Named memory region                    | [Physical layout](docs/reference/physical-layout.md)                  |

For repeated reads from the same input, [prepare the resource once](docs/guides/prepared-resources.md)
and keep it open until the last scan finishes.

[Documentation](docs/README.md) · [Release notes](docs/release-notes/unreleased-0.x.md) · [Apache 2.0](LICENSE)
