# Prepare and reuse resource views

Use this guide when the caller needs to inspect, select, scan, or reuse prepared
resources. For a single extraction with automatic cleanup, start with the
[direct extraction API](../../README.md#direct-extraction). Examples below are
Java method-body fragments; the caller supplies the named sources, queries, and sinks.


## Prepare and select views

Java and Android callers use `KernelResources.prepare(...)` to obtain
resource views. Pass selected views to a direct provider or to
`analyzePrepared(...)`. On Android, `AndroidBtfProvider` and
`AndroidSymbolProvider` accept prepared resources, and
`AndroidKernelExtractors.analyzer()` exposes the same blocking analyzer.
Keep each owner open through the call and close it on every exit path.

Explicit conversion with `AndroidBtfConversions` or `KernelBtfConversions`
returns a separate conversion outcome. Its material cannot be passed to
`KernelExtractors.btf()`. For a standalone table, pass
`KernelSource.rawBtf(source, target)` to `KernelResources.prepare(...)`
and select the resulting `BtfTable`.

The resource preparation API is a separate caller-owned step for raw ARM64
Images and supported Android boot v3/v4 images. It returns a bounded Image view
whose reads remain valid until the `PreparedResources` owner is closed:

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.androidBoot(source));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        Arm64Image image = prepared.resources().stream()
                .filter(Arm64Image.class::isInstance).map(Arm64Image.class::cast)
                .findFirst().orElse(null);
        if (image == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ByteChunk header = image.readFully(56, 8);
    }
}
```

Preparation recognizes raw Images and gzip/legacy LZ4 Image payloads. It does
not transfer ownership to the analyzer. Check the preparation outcome, select
the resources from `PreparedResources`, keep that owner open through
`analyzePrepared(...)`, then close it. For example:

```java
PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
if (preparation instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources owner = ready.resources()) {
        Arm64Image image = owner.resources().stream()
                .filter(Arm64Image.class::isInstance).map(Arm64Image.class::cast)
                .findFirst().orElse(null);
        if (image == null) {
            // Inspect owner.attempts(); Ready may contain no matching resource.
            return;
        }
        ExtractionOutcome<CombinedFactReport> result = KernelExtractors.analyzer()
            .analyzePrepared(request, List.of(image));
    }
}
```

## Prepare BTF and symbol sources

Standalone raw BTF snapshots, `System.map`, saved kallsyms text, and proc
kallsyms snapshots use the same preparation owner. The BTF target and symbol
address space are declarations supplied when selecting the source:

```java
PreparationOutcome outcome = KernelResources.prepare(
    KernelSource.rawBtf(btfSource, BtfTarget.AARCH64_LE));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        BtfTable table = prepared.resources().stream()
                .filter(BtfTable.class::isInstance).map(BtfTable.class::cast)
                .findFirst().orElse(null);
        if (table == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ByteChunk header = table.readFully(0, 24);
    }
}

PreparationOutcome symbols = KernelResources.prepare(
    KernelSource.systemMap(systemMapSource));
if (symbols instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        SymbolText text = prepared.resources().stream()
                .filter(SymbolText.class::isInstance).map(SymbolText.class::cast)
                .findFirst().orElse(null);
        if (text == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ByteChunk firstRecord = text.readFully(0, 64);
    }
}
```

`sysfsBtf`, `kallsymsText`, and `procKallsyms` select their source declarations
explicitly. These resources are bounded read-only views; preparing text only
checks the first complete record and does not replace the Symbol provider's
full scan or its existing extraction and streaming limits.

## Prepare and scan device trees

For device-tree material, choose one of the four source factories. A raw FDT
returns selector 0, vendor_boot returns children in DTB order, DTBO returns
entry metadata without choosing an overlay, and ELF returns FDTs found inside
file-backed `PT_LOAD` spans:

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.dtbo(dtboSource));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof FdtBlob blob) {
                byte[] header = new byte[40];
                blob.readFully(0, header.length).asReadOnlyBuffer().get(header);
                blob.childIndex().ifPresent(index -> System.out.println("selector=" + index));
                blob.dtboEntry().ifPresent(entry -> System.out.println("DTBO id=" + entry.id()));
            }
        }
    }
}
```

The caller selects base and overlay order. Padding remains part of a DTBO
entry's declared input span; the FDT view ends at its own `totalsize`.
After preparation, select the `FdtBlob` resources and scan them directly. Keep
every selected resource's `PreparedResources` owner open until the blocking
call returns:

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.vendorBoot(vendorBoot));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        FdtBlob base = prepared.resources().stream()
                .filter(FdtBlob.class::isInstance).map(FdtBlob.class::cast)
                .filter(blob -> blob.childIndex().orElse(-1) == 0)
                .findFirst().orElse(null);
        if (base == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ExtractionOutcome<AnalysisSummary> scan = KernelExtractors.scanDeviceTree(base, sink);
    }
}
```

For overlays, call `KernelExtractors.scanDeviceTree(base, orderedOverlays, sink)`.
The former `DeviceTreeView`/`KernelInput` direct-scan overload has been removed;
selection and preparation now happen before the scan call.

## Prepare ELF section views

An ELF vmlinux preparation returns the validated BTF, symbol table, code, and
data section views under the same owner:

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.elfVmlinux(vmlinux));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof ElfSymbolTable symbols) {
                ByteChunk header = symbols.readFully(0, 24);
                int sectionIndex = symbols.sectionIndex();
                AddressSpace space = symbols.addressSpace(); // STATIC_VIRTUAL
            }
        }
    }
}
```

## Reuse selected resources in an analysis

For BTF and Symbol analysis over resources already prepared by the caller, keep
the owning `PreparedResources` open for the synchronous call and pass only the
views selected for that analysis:

```java
var preparedOutcome = KernelResources.prepare(KernelSource.arm64Image(source));
if (preparedOutcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        var outcome = KernelExtractors.analyzer().analyzePrepared(
            request, prepared.resources());
        // Inspect the completed CombinedFactReport or its terminal outcome.
    }
}
```

The prepared analyzer borrows each selected owner for the duration of the call;
the caller remains responsible for closing the prepared resources.

## Bind selected device-tree children

For typed DeviceTree and PhysicalLayout analysis, bind each selected
`DeviceTreeChild` to its prepared `FdtBlob`. The selector still comes from the
request, while the blob supplies the bounded bytes and provenance. A view with
any unbound child is skipped as a whole; the prepared root is not reopened.

```java
DeviceTreeChild child = DeviceTreeChild.index(input, 0);
FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(
    DeviceTreeView.base(child), "/chosen", "bootargs");
var outcome = KernelExtractors.analyzer().analyzePrepared(
    AnalysisRequest.of(property), List.of(), Map.of(), Map.of(child, fdtBlob), List.of());
```

## Supply initialized-object mappings

For initialized-object facts, pass the `_text` byte offset for each selected
Image in the same call. The mapping uses the selected `Arm64Image` instances as
identity keys; an Image without a mapping still participates in BTF and Symbol
analysis but does not run the StaticData phase.

```java
var offsets = new java.util.IdentityHashMap<Arm64Image, UInt64>();
offsets.put(image, textImageOffset);
var outcome = KernelExtractors.analyzer().analyzePrepared(
    request, prepared.resources(), offsets, List.of());
```

For named firmware regions and independent physical-address queries, see the
[PhysicalLayout reference](../reference/physical-layout.md). It defines the
query contract and provides the complete ELF child-selection example.

See the [Code analysis reference](../reference/code-analysis.md) for bounded
Android decoder and member-relation operations.
