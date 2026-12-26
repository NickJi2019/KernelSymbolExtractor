# Private Java SLEIGH runtime

This is build input for the single production `SleighDecoderFactory`, not a public API or a second backend.
`../main/sleigh/backend.properties` owns the upstream revision, archive and SLA identities. The Gradle
build verifies the clean upstream checkout and original archive before generating six narrowly adapted
sources. `upstream-sources.txt` enumerates the remaining source inputs; original headers are preserved.

The adaptations remove application bootstrap from memory SLA loading, preserve cancellation and failure
classification, bound p-code emission, clear per-window prototypes, and replace one host equality helper
with its equivalent JDK operation. The constructor's digest token is filled from the shared descriptor.
Each runtime owns its language, context and bounded PC/window ledger. No decoder state is shared across runtime
instances and no runtime file, native allocation or background worker is created.

JDK 25 compiles the fixed sources with `--release 17`. The first R8 pass uses official JARs only as a build
classpath; the second pass accepts only the closure and JDK 17. `runtime-keep.pro` roots the general
runtime operations, not a fixed test input. Shadow then relocates `ghidra`, `generic` and `com.google`
under `io.github.nickji2019.kernelsymbolextractor.internal.sleigh.shaded`; KSE runtime wrappers retain
their internal package. Adapter imports refer to that relocated namespace. The ordinary engine JAR
embeds the result, licenses and notices. Consumers need neither Ghidra nor Guava dependencies.

The sources artifact includes this directory, the selected upstream sources, generated adaptations and
the Gradle adaptation/relocation recipe. JNI exists only in `src/sleighOracle`, an explicitly invoked test
oracle excluded from publication. The former J1 opt-in evaluation script is retired; production verification
uses `sleighTest`, `packagedSleighTest` and `javaSleighDifferentialTest`.
