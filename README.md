# Kernel Symbol Extractor

Kernel Symbol Extractor provides Java object APIs for extracting kernel type,
symbol, initialized object, device-tree, and physical-layout evidence from
kernel artifacts and metadata.

The first public release is `0.1.0`. It contains two artifacts:

| Artifact | Maven coordinate | Use |
| --- | --- | --- |
| Engine | `io.github.nickji2019:kernel-symbol-extractor:0.1.0` | Java API and Kotlin/JVM implementation for BTF, symbols, initialized objects, device tree, and physical layout. |
| Android facade | `io.github.nickji2019:kernel-symbol-extractor-android:0.1.0` | Android-facing Java APIs; depends on the engine artifact. |

The engine targets Java 17 bytecode. The Android artifact has a minimum Android
API level of 31. Both artifacts are published under the Apache License 2.0.

This is the first public `0.x` release. Public APIs may change between `0.x`
versions. Instruction decoding and Code analysis are not part of this release;
the research work remains on the `codex/code-research-preserved` branch.

## Examples

- [Java consumer](samples/java-consumer/src/main/java/io/github/nickji2019/kernelsymbolextractor/sample/JavaConsumerSmoke.java)
- [Android consumer](samples/android-consumer/src/main/java/io/github/nickji2019/kernelsymbolextractor/sample/android/AndroidConsumerSmoke.java)

## Build

Use JDK 21 to build the repository. The published engine bytecode targets Java
17 for consumers.
