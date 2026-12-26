# 0.1.0 (planned)

The first release is planned as version `0.1.0` and contains two artifacts:

- `io.github.nickji2019:kernel-symbol-extractor:0.1.0`
- `io.github.nickji2019:kernel-symbol-extractor-android:0.1.0`

The engine provides Java 17 compatible APIs backed by a Kotlin/JVM
implementation for symbol lookup, BTF type facts, initialized data, device
trees, and physical layout. The Android facade depends on the engine artifact and requires
`compileSdk` 37 or later. The [Android example](../tutorials/android.md#android-compatibility)
targets devices running API 31 or later. Neither artifact bundles native code.

[Public APIs may change between `0.x` versions](../reference/module-boundaries.md#api-compatibility). The artifact
coordinates and
consumer setup are documented in the [repository README](../../README.md).
This file records the intended release contents; it does not report that the
artifacts have been published or tested as release artifacts.

## Known limitations

- Kernel images can omit symbols or type information. A completed request can
  have no usable answer. [Check each query](../guides/reading-results.md).
- Callers select the device tree and overlay order. A firmware region alone
  cannot establish a runtime address.
- Applications are responsible for matching supplied metadata to their target
  kernel and for deciding whether the returned evidence is sufficient.
