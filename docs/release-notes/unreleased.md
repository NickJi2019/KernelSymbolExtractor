# Unreleased notes

High-level synchronous extraction is retained. New `extractAsync`, `ExtractionTask`, immutable progress snapshots and per-task `ExtractionOptions` support background work and bounded independent-source concurrency. See [usage and lifecycle](../guides/async-extraction.md).

Compatibility: source methods may now execute on library workers by default. Use `maxParallelSources=1` on synchronous calls to retain calling-thread execution. Progress is step-based, and input backing resources must remain available until task terminal. Explicit prepared/external-provider APIs keep their existing contracts. Parallel fail-fast can observe a different failure subset from serial execution.

The next release version is not assigned. These changes are not present in the published 1.0.0 artifacts. Coordinates, report/output contracts and caller-owned serialization remain unchanged; 1.0.0 will not be overwritten.
