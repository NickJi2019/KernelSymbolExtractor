# Kernel Symbol Extractor

Kernel Symbol Extractor is a Java object API with a Kotlin/JVM engine. Callers
provide artifact objects and typed queries; the library returns immutable Java
results. Callers own serialization, persistence, and interpretation under
their own schemas.
There is no CLI.

The Maven group is `io.github.nickji2019`.

| Module | Artifact | Role |
|---|---|---|
| `:engine` | `kernel-symbol-extractor` | Java request, input, and result objects plus blocking provider execution and stateless merge |
| `:android` | `kernel-symbol-extractor-android` | Android facade with a same-version dependency on the main artifact |

The public query contract uses `FactQuery<T>`, `AnalysisRequest`, and typed
`FactResult<T>` values. Direct provider calls return `ProviderFactReport`; the
blocking analyzer and merge return `CombinedFactReport`. Both implement
`FactReport`, which resolves results by query object and exposes the shared
provider/source evidence graph. Reports do not expose parser-specific report
types or string-key fact lookup.

The names and addresses in this example are synthetic and cannot be used
unchanged against a real kernel. A real caller must provide resources, symbols,
and ranges that it has selected and validated.

```java
FactQuery.MemberOffset offset = FactQuery.memberOffset("ExampleStruct", List.of("state"),
    new VerificationPolicy.RequireIndependentFamilies(1));
FactQuery.SymbolLookup exampleSymbol = FactQuery.symbol("example_object", AddressSpace.TEXT_RELATIVE,
    new VerificationPolicy.RequireIndependentFamilies(1));
AnalysisRequest request = AnalysisRequest.of(offset, exampleSymbol);

ArtifactSource boot = /* caller-owned Android boot source */;
var prepared = KernelResources.prepare(KernelSource.androidBoot(boot));
if (prepared instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources owner = ready.resources()) {
        Arm64Image image = (Arm64Image) owner.resources().get(0);
        var btf = KernelExtractors.btf().extract(AnalysisRequest.of(offset), image);
        var symbols = KernelExtractors.symbols().extract(AnalysisRequest.of(exampleSymbol), image);
        if (btf instanceof ExtractionOutcome.Completed<ProviderFactReport> btfDone
                && symbols instanceof ExtractionOutcome.Completed<ProviderFactReport> symbolDone) {
            var outcome = KernelExtractors.merge(request, List.of(btfDone.report(), symbolDone.report()));
            if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
                FactReport report = done.report();
    FactResult<FactValue.OffsetValue> usage = report.result(offset);
    if (usage.usable()) {
        UInt64 byteOffset = usage.candidates().get(0).value().value();
        // The caller chooses whether and how to project this fact.
    }
            }
        }
    }
}
```

Equal typed values retain all evidence. Different values remain separate and
produce `CONFLICT`. A value is usable only when it is unique, complete, and
satisfies the query's verification policy. The library does not decide which
candidate a consumer should select.

An initialized-object query declares the object the caller wants to inspect.
The blocking analyzer plans its layout and symbol dependencies internally and
returns them as `SupportingFact` references in the same `CombinedFactReport`;
those hidden dependencies do not become top-level request entries.
Callers that already have a `FactReport` with the exact layout and
`TEXT_RELATIVE` symbol dependencies can also decode a selected prepared Image
directly. The request may mix Image objects with unsupported module objects;
the direct result keeps the caller's query order and leaves module objects
unsupported.

Keep the `PreparedResources` owner open until `extractStaticData` returns.
For each Image object, `dependencies` must include its Image-scoped
`StructLayout` and `TEXT_RELATIVE` `SymbolLookup` queries with the same type,
symbol, and verification policy. `textImageOffset` is the byte offset of the
kernel `_text` address inside the selected Image view.

```java
void decode(ArtifactSource source, FactReport dependencies, UInt64 textImageOffset) {
    FactQuery.InitializedObject object = FactQuery.initializedObject("example_object", "ExampleStruct");
    AnalysisRequest request = AnalysisRequest.of(object);
    PreparationOutcome prepared = KernelResources.prepare(KernelSource.androidBoot(source));
    if (prepared instanceof PreparationOutcome.Ready ready) {
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> result = KernelExtractors.extractStaticData(
                    request, image, dependencies, textImageOffset);
        }
    }
}
```

Android callers can explicitly prepare BTF with `AndroidBtfConversions`, use
`AndroidBtfProvider` and `AndroidSymbolProvider` for direct queries, or pass
caller-selected prepared resources to `AndroidKernelExtractors.analyzer().analyzePrepared(...)`.
The public engine entry points are `KernelExtractors.btf()`, `.symbols()`,
`.staticData()`, `.analyzer()`, and `.merge()`. An external provider can be
supplied directly by a caller; the analyzer validates that it declares support
for each requested query and rejects undeclared candidate results.

The resource preparation API is a separate caller-owned step for raw ARM64
Images and supported Android boot v3/v4 images. It returns a bounded Image view
whose reads remain valid until the `PreparedResources` owner is closed:

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.androidBoot(source));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        Arm64Image image = (Arm64Image) prepared.resources().get(0);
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
        Arm64Image image = (Arm64Image) owner.resources().get(0);
        ExtractionOutcome<CombinedFactReport> result = KernelExtractors.analyzer()
            .analyzePrepared(request, List.of(image));
    }
}
```

Standalone raw BTF snapshots, `System.map`, saved kallsyms text, and proc
kallsyms snapshots use the same preparation owner. The BTF target and symbol
address space are declarations supplied when selecting the source:

```java
PreparationOutcome outcome = KernelResources.prepare(
    KernelSource.rawBtf(btfSource, BtfTarget.AARCH64_LE));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        BtfTable table = (BtfTable) prepared.resources().get(0);
        ByteChunk header = table.readFully(0, 24);
    }
}

PreparationOutcome symbols = KernelResources.prepare(
    KernelSource.systemMap(systemMapSource));
if (symbols instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        SymbolText text = (SymbolText) prepared.resources().get(0);
        ByteChunk firstRecord = text.readFully(0, 64);
    }
}
```

`sysfsBtf`, `kallsymsText`, and `procKallsyms` select their source declarations
explicitly. These resources are bounded read-only views; preparing text only
checks the first complete record and does not replace the Symbol provider's
full scan or its existing extraction and streaming limits.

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
        FdtBlob base = (FdtBlob) prepared.resources().get(0);
        ExtractionOutcome<AnalysisSummary> scan = KernelExtractors.scanDeviceTree(base, sink);
    }
}
```

For overlays, call `KernelExtractors.scanDeviceTree(base, orderedOverlays, sink)`.
The former `DeviceTreeView`/`KernelInput` direct-scan overload has been removed;
selection and preparation now happen before the scan call.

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

For large symbol or BTF scans, the blocking scan APIs stream provisional records
to a caller-owned sink. A record is usable only after the complete outcome and
its source, provider, and fact terminal states confirm completion. Android code
scanning uses `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` and reports raw words plus typed decoder outcomes; consumers
own instruction interpretation.

For an Android-only local call-argument query, keep the prepared `Arm64Image`
owner open and provide caller-asserted symbol roles plus a function window from
that same Image:

The names and addresses in this example are synthetic and cannot be used
unchanged against a real kernel. A real caller must provide resources, symbols,
and ranges that it has selected and validated.

```java
CodeCallArgumentQuery query = new CodeCallArgumentQuery(textImageOffset,
    List.of(
        new CodeCallSymbolBinding("TEXT", "_text", textAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.EMBEDDED_KALLSYMS, true),
        new CodeCallSymbolBinding("CALLER", "example_setup", callerAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.EMBEDDED_KALLSYMS, true),
        new CodeCallSymbolBinding("TARGET", "example_resource_create", targetAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.EMBEDDED_KALLSYMS, true)),
    List.of(new CodeCallFunctionWindow("example_setup", callerAddress,
        callerEndAddressExclusive, SymbolAddressCoordinate.KERNEL_VIRTUAL)),
    "all addresses were selected from this prepared Image", "example_setup",
    "example_resource_create", CodeCallArgumentRegister.X1);
ExtractionOutcome<CodeCallArgumentReport> outcome =
    AndroidKernelExtractors.analyzeCodeCallArgument(image, query);
if (outcome instanceof ExtractionOutcome.Completed<CodeCallArgumentReport> done) {
    for (CodeCallArgumentSite site : done.report().sites()) {
        for (CodeCallArgumentCandidate candidate : site.candidates()) {
            UInt64 rawArgumentBits = candidate.rawValue(); // exact unsigned X-register bits at BL
        }
    }
}
```

A matching call always remains `UNRESOLVED` with a `SITE_LOCAL_CONSTANT`
value, when one is proved, and an `all_paths_unproved` frontier. The report is
`PARTIAL` when any matching call or incomplete site census exists; `COMPLETE`
means the bounded window was fully decoded and contains no matching direct call.
The caller-provided window and same-Image assertion do not prove control-flow
reachability or symbol authenticity. KSE does not interpret or round the raw
argument.

The engine handles raw BTF, sysfs BTF snapshots, BTF embedded in supported ARM64
Image formats, ELF `vmlinux` BTF, symbol maps/text, ELF symbol tables, Android
boot images, FDT/DTBO views, and the currently implemented static-data and
physical-layout facts. Input preparation, child/view selection, and source
identity remain caller responsibilities. The current physical-layout provider
can report a named region declared by the selected FDT view's UEFI `MemoryMap`
text. That declaration does not establish the kernel's runtime load address or
the DRAM physical base. See the [PhysicalLayout API reference](docs/reference/physical-layout.md)
for query, result, and evidence semantics. `.ko` parsing and filesystem/container
unpacking are not provided.

The caller selects the ELF FDT child explicitly and uses the same view for each
independent physical query. The blocking analyzer returns one typed report:

```java
KernelInput.ElfWithDeviceTrees elf = (KernelInput.ElfWithDeviceTrees)
    KernelInput.elfWithDeviceTrees(source);
DeviceTreeChild selected = DeviceTreeChild.elfOffset(elf, childOffset, childSize);
DeviceTreeView view = DeviceTreeView.base(selected);
FactQuery.PhysicalRegion kernelRegion = FactQuery.physicalRegion(view, "Kernel");
FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
FactQuery.KernelPhysicalOffset dramBase = FactQuery.kernelPhysicalOffset(view);

PreparationOutcome preparation = KernelResources.prepare(KernelSource.elfWithDeviceTrees(source));
if (preparation instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        FdtBlob blob = (FdtBlob) prepared.resources().get(0);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
            AnalysisRequest.of(kernelRegion, load, dramBase), List.of(), Map.of(),
            Map.of(selected, blob), List.of());
        if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
            FactReport report = done.report();
            FactResult<FactValue.PhysicalRegionValue> region = report.result(kernelRegion);
            FactResult<FactValue.PhysicalAddressValue> loadResult = report.result(load);
            FactResult<FactValue.PhysicalAddressValue> offsetResult = report.result(dramBase);
            // A region candidate is a firmware declaration; it does not fill either address query.
        }
    }
}
```

On Android, use `AndroidKernelExtractors.analyzer()` with the same request and
caller-selected input. The isolated Java and Android consumer projects contain
blocking examples that assert the region result, independent load/offset
`NO_CANDIDATE` results, and typed supporting property evidence.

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

For development and verification commands, see
[`docs/plan/MASTER-PLAN.md`](docs/plan/MASTER-PLAN.md) and
[`docs/development/engineering-standards.md`](docs/development/engineering-standards.md).
