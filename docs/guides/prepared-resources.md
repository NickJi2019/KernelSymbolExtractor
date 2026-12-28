# When to prepare resources yourself

**English** · [简体中文](prepared-resources_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

For one request over symbols or BTF, use
[direct extraction](../tutorials/extraction.md#boot-image). It closes its own views.

Prepare explicitly when you need to select a child, inspect bytes or reuse
a decoded image across calls.

| What do you need?                                    | Guide                                            |
|------------------------------------------------------|--------------------------------------------------|
| Run two requests over one boot image                 | [Reuse an Image](reuse-image.md)                 |
| Evaluate rules on a prepared Image | [Configure an extractor and read the report](code-provider.md) |
| Inspect a raw BTF table, symbol text or ELF sections | [Inspect metadata](inspect-metadata.md)          |
| List trees, select a base or apply overlays          | [Select and scan a device tree](device-trees.md) |
| Read initialized data using a known mapping          | [Map an Image](initialized-data.md)              |

With [asynchronous extraction](async-extraction.md#when-to-release-inputs) in the current source, the library still manages preparation. Keep inputs available until the task ends.

## Who closes what?

1. Supply an [immutable source](../tutorials/first-symbol.md#read-a-large-file-without-copying-it)
   to `KernelResources.prepare`. Preparation blocks the calling thread.
2. Handle `Rejected`, `Failed` or `Cancelled` before accessing resources.
   Only `Ready` provides an owner. Open it in try-with-resources.
3. Inspect `resources()` and `attempts()`. A ready owner can have no matching
   view. Select by type and, for multiple children, by the intended coordinates.
4. Keep every owner open through the last read or analyzer call. The analyzer
   borrows views. It never takes responsibility for closing their owners.
5. Check the [analysis outcome](reading-results.md#did-the-call-return-a-report)
   separately from preparation. Do not use a view after closing its owner.

The guides show Java method bodies. Use a method that can propagate
`IOException` for range reads. On Android, call these methods off the UI thread.
Use `AndroidKernelExtractors.analyzer()` for the Android facade.
