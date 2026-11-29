# Unreleased 0.x API changes

The initialized object API has changed incompatibly. `AndroidKernelAnalyzer`,
`KernelAnalysisInput`, `KernelAnalysisRequest`, `KernelQuery`, `QueryResult`,
`KernelAnalysisReport`, and `ObjectResolution` have been removed. Use
`AnalysisRequest.withObjectDependencies(...)`, `KernelExtractors.analyzer()`
with caller selected BTF, Symbol and StaticData provider calls, and read the
object and its visible layout and symbol dependencies from `CombinedFactReport`.

`StaticDataInput.AndroidBootForAnalysis` is accepted by the blocking analyzer;
direct StaticData calls use `AndroidBootWithFacts`. BTF conversion remains an
explicit caller step. The analyzer returns all conflicting dependency candidates
and evidence, with no initialized object value when a required dependency is
ambiguous. The current snapshot is for local staging, not a Maven Central release.

The Android Code API changed incompatibly in D. `AndroidCodeProvider`,
`CodeReport`, `CodeWindow`, `ProbeSpec.CodeSpEl0Read`, `RecognitionCall.Code`,
and the three Code-specific `EvidenceLocation` variants were removed.
Use the blocking `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` entry. It streams one `CodeWord` for every raw instruction word,
with its PC, Image offset, typed decode state, and a final `CodeScanSummary`.
The caller owns instruction interpretation, including `SP_EL0` decisions.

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
