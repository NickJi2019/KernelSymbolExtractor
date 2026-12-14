# Unreleased 0.x API changes

The first-release publication set has two same-version coordinates:
`io.github.nickji2019:kernel-symbol-extractor` contains the Java API and JVM
engine, and `io.github.nickji2019:kernel-symbol-extractor-android` contains
the Android facade and depends on the main artifact. The former separate API
and engine coordinates are not published. This topology change is local
staging work and does not indicate a Maven Central release.

The initialized-object query still plans each object's layout and symbol
dependencies internally. Those hidden facts remain available through
`SupportingFact` references in `CombinedFactReport`; they are not top-level
request entries. The previous analyzer accepted caller-declared `KernelInput`
roots through `KernelAnalyzer.analyze(...)`; A4d removes those overloads and
requires caller-owned prepared resources. The earlier
`AnalysisRequest.withObjectDependencies(...)` path and
`StaticDataInput.AndroidBootForAnalysis` have also been removed. Direct
StaticData calls continue to use `AndroidBootWithFacts`, and direct BTF
conversion remains available. The prepared analyzer preserves conflicting
dependency candidates and evidence, and produces no initialized-object value
when a required dependency fails or conflicts. This implementation snapshot is
for local staging, not a Maven Central release.

A4a adds `KernelAnalyzer.analyzePrepared(AnalysisRequest,
List<? extends KernelResource>)` and its overload with explicit
`ProviderCall<?>` values. The caller selects already prepared views and keeps
their owners open through the call. External providers execute before built-in
prepared Symbol and BTF extraction; built-in observations retain one provider
and source attempt per selected resource. The prepared path searches the full
`Arm64Image` view for BTF, including bytes beyond a declared Image size. Before
A4d removed the legacy root overloads, that path searched only to the declared
Image size. Analyzer projection, typed report merge, and owner admission failures follow the
prepared contract recorded in the plan. This is a local staging snapshot, not
a Maven Central release.

A4d removes both `KernelAnalyzer.analyze(...)` overloads that accepted
`KernelInput` roots and opened or owned those roots inside the analyzer. Prepare
with `KernelResources.prepare(KernelSource)`, inspect the preparation outcome,
select the resources to analyze, and keep their `PreparedResources` owner open
through `analyzePrepared(...)`. Independent direct conversion, scan, and
`DeviceTreeChild` APIs remain available. This is an incompatible 0.x API
change; this entry describes the local dirty `0.1.0-SNAPSHOT` staging artifacts
only and does not authorize replacing a published version.

The Android Code API changed incompatibly in D. `AndroidCodeProvider`,
`CodeReport`, `CodeWindow`, `ProbeSpec.CodeSpEl0Read`, `RecognitionCall.Code`,
and the three Code-specific `EvidenceLocation` variants were removed.
Use the blocking `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` entry. It streams one `CodeWord` for every raw instruction word,
with its PC, Image offset, typed decode state, and a final `CodeScanSummary`.
The caller owns instruction interpretation, including `SP_EL0` decisions.

A3c adds blocking `KernelExtractors.extractStaticData(AnalysisRequest,
Arm64Image, FactReport, UInt64)` for caller-selected prepared Images. It uses
the typed object query's exact layout and `TEXT_RELATIVE` symbol dependencies,
preserves mixed request order, and reports module objects as unsupported. The
existing legacy StaticData provider and analyzer path remain available during
this migration batch. Prepared Image candidates retain Image-local locations
and root/container provenance. The non-DENIED prepared projection, provenance,
provider/report, source-failure, JVM, Android host, and isolated consumer gates
have passed. The shared Image read-denial classification is still open pending
its separately approved cross-batch reader revision and regression gates. Keep
the selected `PreparedResources` owner open through the call.
`textImageOffset` is the byte offset of `_text` within that prepared Image view.

The BTF provider input changes from `List<BtfMaterial>` to `BtfInput`.
Use `new BtfInput.Materials(materials)` for explicitly converted sources, or
`new BtfInput.Raw(source, target)` for a standalone BTF table. The latter
supports blocking `KernelExtractors.scan(...)` for direct member offset, type
size, and enum value queries, with provisional scalar records and terminal
source and fact states. The unused `BtfStreamInput.Raw` type is removed.
`KernelRecord.FactEnd.Conflict` no longer carries a distinct value count;
the stream still delivers every candidate. `FailureStage.RESOURCE` identifies
a recoverable allocation failure during a scan. Public request and complete
report size limits remain in this snapshot pending later E batches.

E2a adds blocking `KernelBtfConversions.scanFromSysfsVmlinux`,
`scanFromAndroidBoot`, `scanFromArm64Image`, and `scanFromVmlinux`, with
matching `AndroidBtfConversions` methods. Each explicitly selected route
streams the three scalar BTF query kinds through the same parser as raw BTF.
Container and gzip/legacy LZ4 conversion now use per-call bounded reads and,
for compressed Image bytes, a temporary random-read file instead of a full
Image or BTF byte array. The old `from*` material methods and
`scan(BtfInput.Materials)` remain eager. E2b adds streamed `StructLayout`
records to raw and the four source-specific scans. Layouts arrive as candidate,
type and member records with exact bit offsets; incomplete candidates can be
aborted, and complete layouts are compared token by token for value or conflict.
The compact layout object API retains its existing limits. A failed or cancelled
scan does not produce a usable summary;
callers must also check source, provider, and fact terminals before using
emitted candidates.

E3a removes arbitrary whole-source, row, symbol, and string-table quotas from
the blocking `scanSymbols` text and ELF paths. ELF section headers are read on
demand, and the `_text` anchor check retains only one value and a conflict bit.
The compact `extract` path keeps its existing budgets until E4. A recoverable
allocation failure in the streaming parser is reported as `FailureStage.RESOURCE`;
source read and cleanup failures remain distinct. Embedded kallsyms and Code
capacity are separate E3b/E3c work.

E4d1 removes fixed whole-source, text-byte, record, line/name, ELF-section,
symbol-count, and string-table limits from compact `symbols().extract` for
`SystemMap`, `KallsymsText`, `ProcKallsyms`, and `Vmlinux`. It reuses the
streaming parsers, keeps requested exact/neighbor evidence and only the unique
`_text` anchor needed for text-relative queries, and reports anchor conflicts
as unavailable. Symbol requests and reports are bounded by Java
representation, checked-long arithmetic, and resources actually available on
this route. Source cleanup failure takes precedence over a pending
read/allocation result and prevents report delivery; public method signatures
and the existing record-scan contract do not change.

E4d2 changes the public `BtfData.MAX_BYTES` meaning from the former 128 MiB
limit to `Integer.MAX_VALUE`, the largest table size representable by its
`ByteBuffer`-backed data model. It adds public `BtfDataFillBridge.copyFrom(...)`,
which synchronously copies validated chunks into one owned `BtfData`; callback
errors propagate and incomplete tables are not returned. The five explicit
`KernelBtfConversions.from*` routes now share streaming discovery and remove
their former fixed source, decoded-Image, gzip-header/padding, ELF section/name,
temporary-storage, and BTF-discovery rejection quotas. Inputs still obey format
and integer representation boundaries, checked arithmetic, and available
resources; this does not guarantee that every representable table can be
allocated.

For AndroidBoot and Arm64Image BTF discovery, a geometrically valid embedded
BTF span now claims its bytes: magic-looking sequences inside that span are
treated as table payload, and discovery resumes at the checked span end. This
can turn a previously corrupt or ambiguous result caused by an in-table false
header into a unique conversion. Typed extraction still reports malformed
records in the claimed table and does not fall back to an in-span nested
header. Invalid candidates outside a claimed span remain corrupt, and two
non-overlapping valid tables remain ambiguous. Raw BTF, sysfs, and ELF routes
keep their existing discovery behavior.

F0a-R introduces a keyless typed query and result contract. Build queries with
`FactQuery` factories and `AnalysisRequest.of(...)`; the query’s semantic fields
and `FactScope` now identify a fact. Unscoped factories use `KernelImage`, and
module facts use an explicit `KernelModule(moduleName)` scope. Module addresses
can be represented relative to a named section. `FactReport` exposes typed
`result(query)` values, safe provider/source summaries, and evidence provenance;
it no longer exposes legacy raw parser reports or string-key fact lookup.
External direct providers remain supported through typed `FactEntry` results
and `ProviderFactReport`; those reports can enter the same pure typed merge as
built-in provider results. The engine currently adapts its existing parsers at
the boundary. This API change does not add FDT/DTBO orchestration, physical
layout parsing, `.ko` parsing, or new source preparation.

The former report API has been removed without a compatibility facade.
`AndroidKernelRecognizer`, `AndroidKernelReports`, `RecognitionReport`,
`CandidateResult`, `FactLookup`, `CandidateFactReport`, `MergedReport`, and the
other legacy report DTOs are no longer available. Android callers should use
`AndroidKernelExtractors.analyzer()` with `KernelExtractors` providers and
`ProviderCall` inputs, or call a typed provider directly; inspect facts through
`FactReport.result(query)`. `KernelExtractors.merge(...)` accepts typed
`ProviderFactReport` objects and returns the same `CombinedFactReport` model as
the analyzer. Object-based reports preserve shared `ProviderAttempt` and
`SourceAttempt` references across their evidence graph. This is an incompatible
change within the unreleased `0.x` line; consumers must recompile and migrate.

F2 adds blocking typed queries for a named physical region, kernel physical
load, and kernel physical offset, each bound to an explicitly selected FDT
view. The current provider can return a `PHYSICAL_LAYOUT` candidate from the
supported UEFI `[MemoryMap]` text in `/sw/uefi/uefiplat:payload`; its evidence
means firmware declaration only. The region base is not used to infer either
address query. On a successfully scanned view without another source, load and
offset each return a complete `NO_CANDIDATE`; those provider paths remain
`NOT_RUN` until their gates close.

A3b changes Symbol extraction to consume caller-prepared `KernelResource` views.
`KernelExtractors.symbols()` now accepts `KernelResource` in `supports` and
`extract`, and `KernelExtractors.scanSymbols` / `KernelScan.scanSymbols` accept
`KernelResource`. Prepare a System.map, saved kallsyms/proc snapshot, Android
boot Image, or ELF vmlinux with `KernelResources.prepare(KernelSource...)`, then
pass the returned `SymbolText`, `Arm64Image`, or `ElfSymbolTable` view directly
to the Symbol entry point while its `PreparedResources` owner remains open.
This is an incompatible API change in the unreleased 0.x line; callers must
recompile and migrate. The implementation is under independent review, and the
latest source revision's full/focused tests remain `NOT_RUN` because the scoped
engine clean failed before tests started.

A3d changes the public DeviceTree scan API incompatibly. The former
`scanDeviceTree(DeviceTreeView, List<KernelInput>, DeviceTreeRecordSink)`
signature has been removed from both JVM and Android facades. Prepare the
selected source with `KernelResources.prepare(KernelSource...)`, select its
`FdtBlob` resources, then call `scanDeviceTree(FdtBlob, sink)` for a single
base or `scanDeviceTree(FdtBlob, orderedOverlays, sink)` for a composite. Keep
all selected `PreparedResources` owners open until the synchronous scan returns.
