# PhysicalLayout API reference

**English** · [简体中文](physical-layout_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Run the [complete physical region example](../tutorials/extraction.md#physical-layout)
with the bundled DTB before adapting the ELF selection below.

## Scope

`FactQuery.physicalRegion(view, label)`,
`FactQuery.kernelPhysicalLoad(view)`, and
`FactQuery.kernelPhysicalOffset(view)` are separate `KernelImage` queries. Each
requires a caller-selected `DeviceTreeView` whose root is present in the same
blocking analysis call. For an ELF that contains FDT spans, create the view from
an explicit `DeviceTreeChild.elfOffset(input, offset, totalSize)` selection.
The library does not select an ELF child, vendor_boot child, or overlay order
from a filename or partition identity.

## Region result

The current `PHYSICAL_LAYOUT` provider reads the exact `payload` property at
`/sw/uefi/uefiplat` from the selected view and parses the supported text
`[MemoryMap]` form. A matching row produces a
`FactValue.PhysicalRegionValue(label, PhysicalRange(base, size))` candidate.
The label match is exact and case-sensitive. `PhysicalRange` is non-empty and
uses checked unsigned arithmetic for its exclusive end.

The evidence method identifies a firmware declaration. Candidate evidence
points to the complete matching text row and its source provenance. The result's
`supportingFacts()` contains the typed `DeviceTreeProperty` result for the
property used by the provider, including its exact bytes and device-tree source evidence.
Callers should retain the report and inspect the fact state, `complete` flag,
all candidates, attempts, diagnostics, evidence method, source and location.
Equal rows can share one value candidate while retaining separate row evidence;
different values remain visible as a conflict.

## Load and DRAM base

The selected `MemoryMap` row is only a region declaration. Its base is not
promoted to `kernel_phys_load` or `kernel_phys_offset`. With a successfully
scanned, supported view and no separate source for those facts, each address
query has its own complete `NO_CANDIDATE` result and attempt. A failed,
unavailable, or unsupported selected FDT observation propagates its terminal
state and reason rather than being reported as an empty successful scan.

Therefore, `NO_CANDIDATE` means this query returned no candidate. It does not
mean that a runtime address is absent, prove a fallback address, or validate a
device's memory layout. The library does not select a winner or interpret
results under a caller-owned schema. A caller that uses a unique usable load or
offset candidate must make that decision and retain the report evidence.

## Select the matching tree

This example retains [`KernelResources.prepare`](../guides/prepared-resources.md), deprecated in 1.1.0. Keep the selected ELF child bound to its blob until analysis finishes, then close the owner.

Supply the file offset and total size as `UInt64` values from your selected
ELF tree. Use the same source object throughout. If you do not know the
coordinates yet, inspect each prepared blob's origin and size before
choosing a tree. An empty or ambiguous match stops this example.

```java
KernelInput.ElfWithDeviceTrees input = (KernelInput.ElfWithDeviceTrees)
    KernelInput.elfWithDeviceTrees(source);
DeviceTreeChild child = DeviceTreeChild.elfOffset(input, childOffset, childTotalSize);
DeviceTreeView view = DeviceTreeView.base(child);
FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

PreparationOutcome preparation = KernelResources.prepare(KernelSource.elfWithDeviceTrees(source));
if (preparation instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources owner = ready.resources()) {
        var matches = owner.resources().stream()
                .filter(FdtBlob.class::isInstance)
                .map(FdtBlob.class::cast)
                .filter(b -> b.origin().root() == source)
                .filter(b -> b.origin().sourceOffset().equals(childOffset))
                .filter(b -> b.size() == childTotalSize.toBits())
                .collect(java.util.stream.Collectors.toList());
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Expected one matching ELF tree");
        }
        FdtBlob blob = matches.get(0);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
            AnalysisRequest.of(region, load, offset), List.of(), java.util.Map.of(),
            java.util.Map.of(child, blob), List.of());
        if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
            FactReport report = completed.report();
            FactResult<FactValue.PhysicalRegionValue> regionResult = report.result(region);
            FactResult<FactValue.PhysicalAddressValue> loadResult = report.result(load);
            FactResult<FactValue.PhysicalAddressValue> offsetResult = report.result(offset);
        }
    }
}
```

For Android, replace `KernelExtractors.analyzer()` with
`AndroidKernelExtractors.analyzer()`. Both facades block until the complete
report or a typed rejected, failed, or cancelled outcome is returned. For examples of how to bind the input, see the
[Java and Android consumer sources](../../CONTRIBUTING.md#verify-artifact-resolution).

## Evidence limits

An extracted region does not prove that firmware used that row on the running
device. It does not prove the kernel was loaded at the region base, identify a
DRAM base, establish active overlay selection, or validate the device's runtime
address. Those claims require independent source or device evidence. No
runtime-load inference is made from `vendor_boot.kernel_addr`, `dtb_addr`,
`reserved-memory`, FDT presence, or region labels.
