# When to prepare resources yourself

**English** · [简体中文](prepared-resources_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

For one request over symbols or BTF, use
[direct extraction](../tutorials/extraction.md#boot-image). It closes its own views.

In 1.1.0, only `KernelResources.prepare(KernelSource)` is deprecated. For supported fact queries, pass the source and queries to `KernelExtractors.extract`. Keep any configured rules and options.

Use `prepare` when you need the full inventory, a specific child, a bounded read or a view shared across calls. These uses remain supported. No removal is planned. Close the owner returned by `Ready` after the last borrower finishes.

| What do you need?                                    | Guide                                            |
|------------------------------------------------------|--------------------------------------------------|
| Run two requests over one boot image                 | [Reuse an Image](reuse-image.md)                 |
| Evaluate rules on a prepared Image | [Configure an extractor and read the report](code-provider.md) |
| Inspect a raw BTF table, symbol text or ELF sections | [Inspect metadata](inspect-metadata.md)          |
| List trees, select a base or apply overlays          | [Select and scan a device tree](device-trees.md) |
| Read initialized data using a known mapping          | [Map an Image](initialized-data.md)              |

With [asynchronous extraction](async-extraction.md#when-to-release-inputs) (since 1.1.0), the library still manages preparation. Keep inputs available until the task ends.

## Who closes what?

1. Supply a [stable input](../reference/inputs.md#when-can-i-change-or-release-inputs)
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
