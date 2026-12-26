# 0.1.0 preview

The first release is in preparation. Its planned scope includes symbol
lookup, BTF layouts and type queries, mapped static data, device trees and
named firmware regions. Disassembly-based inference is outside this scope.

See [supported input formats](../reference/inputs.md) for prerequisites
and [consumer requirements](../../README.md#consumer-requirements) for setup.

## Public API responsibility packages

Applications using early development snapshots should update imports and
recompile. Sources live in `api.resource`, queries and reports in `api.fact`.
See [API compatibility](../reference/module-boundaries.md#api-compatibility)
and [the full Java example](../tutorials/first-symbol.md).

## Known limitations

- The snapshot still includes experimental Code APIs and platform binaries.
  Applications targeting 0.1.0 should avoid depending on them.
- Kernel images can omit symbol or type information. A completed request can
  have no usable answer. [Check each query](../guides/reading-results.md).
- Callers select the device tree and overlay order. A firmware region alone
  cannot establish a runtime address.
- The Android snapshot packages native code for arm64-v8a. The desktop
  decoder build currently targets macOS arm64.

## Tested environments

The Java sample printed `0x1020` on macOS with JDK 21. The Android sample
built a debug APK with SDK 37. Both used locally staged snapshots. Device
execution and verification of final release artifacts are pending.
