# 0.1.0 — first public 0.x release

Kernel Symbol Extractor `0.1.0` publishes two Maven artifacts:

- `io.github.nickji2019:kernel-symbol-extractor:0.1.0`
- `io.github.nickji2019:kernel-symbol-extractor-android:0.1.0`

The engine provides Java 17 compatible APIs backed by a Kotlin/JVM engine for
BTF type facts, symbol lookup and embedded kallsyms, initialized object data,
device-tree facts, and physical layout evidence. The Android facade requires
Android API 31 or later and depends on the engine artifact.

This is a pre-1.0 release, so public APIs may change between `0.x` versions.
Instruction decoding and Code analysis are not included in the public release.
The separate Code research branch is `codex/code-research-preserved`.
