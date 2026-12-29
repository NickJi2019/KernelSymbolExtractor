# Select and scan a device tree

**English** · [简体中文](device-trees_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

For one DTB, start with the [runnable tree queries](../tutorials/extraction.md#device-tree)
and [node counter](../tutorials/extraction.md#streaming-scans). Use the steps below
when the input contains multiple trees or overlays.

## List the available trees

This example retains [`KernelResources.prepare`](prepared-resources.md), deprecated in 1.1.0. The caller selects the base and overlays and closes their owners after scanning.

Use `KernelSource.rawFdt` for one tree, `vendorBoot` for an ordered DTB list,
`dtbo` for overlay entries or `elfWithDeviceTrees` for FDTs in file-backed
ELF load segments. Supply a `ByteBuffer dtboSource` below. The snippets
show the [ready path](prepared-resources.md#who-closes-what).

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.dtbo(dtboSource));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof FdtBlob blob) {
                System.out.println(blob.origin().sourceOffset() + " size=" + blob.size());
                blob.childIndex().ifPresent(index -> System.out.println("selector=" + index));
                blob.dtboEntry().ifPresent(entry -> System.out.println("DTBO id=" + entry.id()));
            }
        }
    }
}
```

A DTBO entry can contain padding beyond the FDT's own size. Its position
does not establish which overlay was active.

## Scan a selected base

Supply the vendor boot source as `vendorBoot`, the chosen child index as
`int selectedIndex` and a `DeviceTreeRecordSink sink`. Choose the index using
your device information. Do not assume the first child is active.

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.vendorBoot(vendorBoot));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        FdtBlob base = prepared.resources().stream()
                .filter(FdtBlob.class::isInstance).map(FdtBlob.class::cast)
                .filter(blob -> blob.childIndex().orElse(-1) == selectedIndex)
                .findFirst().orElse(null);
        if (base == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        var scan = KernelExtractors.scanDeviceTree(base, sink);
        if (!(scan instanceof ExtractionOutcome.Completed<?>)) {
            System.err.println(scan);
            return;
        }
    }
}
```

Keep sink events provisional. On completion, check provider terminals and
source states in the [scan summary](../tutorials/extraction.md#streaming-scans)
before using a count. Discard provisional output on failure or cancellation. For overlays, call
`KernelExtractors.scanDeviceTree(base, orderedOverlays, sink)` with your
selected blobs in application order. Keep every owner open until it returns.

## Read one property instead

Inside the same owner scope, replace the scan with this query. Bind the
selected child to the exact blob. A missing binding skips the whole view.

```java
DeviceTreeChild child = DeviceTreeChild.index(KernelInput.vendorBoot(vendorBoot), selectedIndex);
FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(
    DeviceTreeView.base(child), "/chosen", "bootargs");
var analysis = KernelExtractors.analyzer().analyzePrepared(
    AnalysisRequest.of(property), List.of(), Map.of(), Map.of(child, base), List.of());
if (!(analysis instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)) {
    System.err.println(analysis);
    return;
}
var result = completed.report().result(property);
if (result.usable()) {
    byte[] bytes = result.candidates().get(0).value().bytes();
    System.out.println("bootargs length in bytes = " + bytes.length);
} else {
    System.err.println(result.state());
    result.diagnostics().forEach(System.err::println);
}
```

The length includes any trailing NUL. Decode the bytes according to the
property type. The example prints only the length to avoid logging boot arguments.

For ELF selection by byte offset, see [firmware regions](../reference/physical-layout.md).
