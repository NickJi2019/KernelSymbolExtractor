# Kernel Symbol Extractor

Kernel Symbol Extractor is a Java object API with a Kotlin/JVM engine. A caller
supplies artifact objects, asks for typed kernel facts, and receives Java
objects. The library does not write a profile, serialize a report, or export a
file. It has no CLI.

The Maven group is io.github.nickji2019.

In this unreleased `0.x` revision, the four typed provider reports gained the
common `CandidateFactReport.fact(key)` view. They are now final classes instead
of records, so clients compiled against an earlier snapshot must recompile.
Their three-argument constructors, accessors, and value equality remain. The
existing raw probe methods and `MergedReport.fact(key)` keep their return types.

| Module | Artifact | Role |
|---|---|---|
| :api | kernel-symbol-extractor | Pure Java request, source, and result objects |
| :engine | kernel-symbol-extractor-engine | Blocking provider execution and stateless merge |
| :android | kernel-symbol-extractor-android | Android facade with same-version engine and API dependencies |

The approved greenfield design's A batch has passed local checks in this unreleased
tree. The new JVM entry `KernelExtractors` accepts `AnalysisRequest` with typed
`FactQuery<T>` and returns `FactReport` candidates. A direct call looks like this:

    FactQuery.MemberOffset query = new FactQuery.MemberOffset(
        "cred.usage", "cred", List.of("usage"),
        new VerificationPolicy.RequireIndependentFamilies(1));
    AnalysisRequest request = new AnalysisRequest(List.of(query));
    ExtractionOutcome<ProviderFactReport> outcome = KernelExtractors.btf()
        .extract(request, List.of(btfMaterial));
    if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> done) {
        FactResult<FactValue.OffsetValue> result = done.report().result(query);
        if (result.usable()) {
            FactValue.OffsetValue value = result.candidates().get(0).value();
            // The caller decides which value to use in its own profile.
        }
    }

`btfMaterial` is a caller supplied `BtfMaterial`. The blocking `analyzer()` accepts
selected `ProviderCall<?>` objects; `merge()` combines completed direct reports.
The minimal synchronous `scan` currently emits records from a completed built-in
provider report. The three artifacts and the legacy calls below remain current
until the later migration and two-artifact publication gates pass.

`KernelExtractors.scanSymbols(input,
selection, sink)` delivers `KernelRecord.SymbolMatch` records to the caller's
blocking sink. Each record remains tentative until the `SourceEnd` is `READY`
and the outer outcome is `Completed`. Text, ELF, and embedded kallsyms paths
have incremental record readers. Text and ELF scans now read sources in bounded
chunks without fixed whole-source, row-count, symbol-count, or string-table
caps; embedded kallsyms and compact report paths retain their existing limits.

For candidate values from several sources, prepare typed inputs, then make one
blocking recognition call. Equal typed values are grouped with all their
evidence; different values remain separate and the fact state is `CONFLICT`.
`confidence` is an evidence level, not a probability. A candidate is directly
usable only when the fact is unique, complete, and meets the request policy.

    ExtractionRequestSet request = new ExtractionRequestSet(List.of(
        new FactRequirement("cred.size", new FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
            true, List.of(new ProbeSpec.BtfTypeSize("cred")), List.of(),
            new VerificationPolicy.RequireIndependentFamilies(1)),
        new FactRequirement("init_cred",
            new FactValueType.AddressType(AddressSpace.TEXT_RELATIVE), true,
            List.of(new ProbeSpec.SymbolAddress("init_cred", AddressSpace.TEXT_RELATIVE)),
            List.of(), new VerificationPolicy.RequireIndependentFamilies(1))));
    BtfConversionOutcome converted = AndroidBtfConversions.fromAndroidBoot(
        bootSource, BtfTarget.AARCH64_LE);
    if (converted instanceof BtfConversionOutcome.Completed ready) {
        ExtractionOutcome<RecognitionReport> outcome = AndroidKernelRecognizer.recognize(
            request, List.of(
                RecognitionCall.btf(List.of(ready.material())),
                RecognitionCall.symbols(new SymbolInput.AndroidBoot(bootSource))));
        if (outcome instanceof ExtractionOutcome.Completed<RecognitionReport> done) {
            FactLookup<FactValue> lookup = done.report().fact("cred.size");
            if (lookup instanceof CandidateResult<FactValue> result && result.usable()) {
                FactValue value = result.candidates().get(0).value();
                List<CandidateEvidence> evidence = result.candidates().get(0).evidence();
                // The caller decides how to use or export value and evidence.
            }
        }
    }

The first recognition slice accepts direct BTF member offsets, type sizes and
enum values, Symbol addresses, and the current Code `SP_EL0` probe. Single
provider candidate reports also cover BTF layouts and initialized objects.
The recognizer still rejects layout, initialized object, and derived probes;
the shared blocking analyzer covers initialized object composition. Recognition currently uses the existing
eager parser budgets; it does not complete the planned streaming capacity work.
No two built-in providers yet extract the same real fact through different
methods, so a real `CROSS_METHOD` result remains unverified.

For an initialized object in an Android boot image, prepare BTF material explicitly,
then submit one ordered fact request with the caller-selected BTF, Symbol and Image
inputs. The call blocks until all source leases and internal work have ended.
The request helper adds visible layout and symbol facts for the object; a conflict
keeps every dependency candidate and its source evidence in the returned report.

    var policy = new VerificationPolicy.RequireIndependentFamilies(1);
    var object = new FactQuery.InitializedObject(
        "cred.initialized", "init_cred", "cred", policy);
    var request = AnalysisRequest.withObjectDependencies(List.of(object));
    var material = ((BtfConversionOutcome.Completed)
        KernelBtfConversions.fromAndroidBoot(bootSource, BtfTarget.AARCH64_LE)).material();
    var outcome = AndroidKernelExtractors.analyzer().analyze(request, List.of(
        new ProviderCall<>(KernelExtractors.btf(), List.of(material)),
        new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(bootSource)),
        new ProviderCall<>(KernelExtractors.staticData(),
            new StaticDataInput.AndroidBootForAnalysis(bootSource, textImageOffset))));
    if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
        FactReport report = done.report();
        FactResult<FactValue.InitializedObjectValue> objectResult = report.result(object);
        if (objectResult.usable()) {
            List<MemberResult> members = objectResult.candidates().get(0).value().value().members();
            // Project the needed members into the caller's own profile format.
        }
        // report.fact("cred.initialized.layout") and .symbol retain all candidates.
    }

Each object member retains its BTF type and an independent read status. A
`kernel_cap_t` value is a struct containing two 32-bit array elements; the
caller decides whether and how to combine those elements for a profile.
Single-provider calls below return the same `CandidateResult` model through
`fact(key)` as the recognition entry. Their raw `ProbeLookup` methods remain available
for source-level diagnostics. `MergedReport.fact(key)` still returns its older
`DerivedFactResult` type, and derived expressions have no direct candidate projection yet.

An Android caller uses `AndroidBtfConversions` to prepare BTF bytes, then calls
`AndroidBtfProvider`, which implements `LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport>`.
Each call blocks until its result and resource cleanup are complete.

    BtfConversionOutcome converted = AndroidBtfConversions.fromAndroidBoot(
        bootSource, BtfTarget.AARCH64_LE);
    if (converted instanceof BtfConversionOutcome.Completed done) {
        LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport> btf = new AndroidBtfProvider();
        ExtractionOutcome<BtfReport> extracted = btf.extract(
            request, List.of(done.material()));
        if (extracted instanceof ExtractionOutcome.Completed ready) {
            BtfReport report = (BtfReport) ready.report();
            FactLookup<FactValue> result = report.fact("cred.size");
            if (result instanceof CandidateResult<FactValue> candidates && candidates.usable()) {
                FactValue value = candidates.candidates().get(0).value();
                List<CandidateEvidence> evidence = candidates.candidates().get(0).evidence();
            }
            // report.typeSize("cred") remains available for raw probe diagnostics.
        }
    }

`MemberOffsetResults` is the shared capability for member-offset queries. The BTF report implements it.

For symbols, the same blocking interface accepts one caller-declared source per
call. The input type chooses the route; the provider reports the byte format it
actually parsed. A caller can submit `SystemMap`, `KallsymsText` (with an explicit
static or runtime address space), `ProcKallsyms`, `Vmlinux`, `Arm64Image`, or
`AndroidBoot`.

    ExtractionRequestSet symbolRequest = new ExtractionRequestSet(List.of(
        new FactRequirement("init_task",
            new FactValueType.AddressType(AddressSpace.TEXT_RELATIVE), true,
            List.of(new ProbeSpec.SymbolAddress("init_task", AddressSpace.TEXT_RELATIVE)),
            List.of(), new VerificationPolicy.RequireIndependentFamilies(1))));
    LegacyKernelEvidenceProvider<SymbolInput, SymbolReport> symbols = new AndroidSymbolProvider();
    ExtractionOutcome<SymbolReport> extracted = symbols.extract(
        symbolRequest, new SymbolInput.AndroidBoot(bootSource));
    if (extracted instanceof ExtractionOutcome.Completed done) {
        SymbolReport report = (SymbolReport) done.report();
        FactLookup<FactValue> task = report.fact("init_task");
        // report.addressOf(...) remains available for raw source outcomes.
    }

Android callers can scan a trusted half-open AArch64 code range with a blocking record sink. Each `CodeWord` carries the raw little-endian machine word, TEXT_RELATIVE PC, Image offset, and a typed decode state. The summary confirms raw coverage; callers decide what the instructions mean. Raw Image and Android boot v3/v4 inputs are supported when the kernel payload is an uncompressed AArch64 Image.

    CodeRange range = new CodeRange(start, end);
    ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
        new CodeInput.AndroidBoot(bootSource, textImageOffset), range, record -> {
            if (record instanceof KernelRecord.CodeWord word) {
                // Consume or store this word according to the caller's needs.
            }
        });

Records are provisional until `outcome` is Completed and its summary reports complete raw coverage. `Other` and `Undecoded` still contain the raw word but provide no inferred operands.

The request contains caller-chosen fact keys and typed probes. A successful
provider call returns a `BtfReport`, `SymbolReport`, or `StaticDataReport`. Each offers
typed probe getters; `ProbeLookup` separates candidate resolution from ordered
per-source results. Getters do not run more extraction or apply caller fact policy.
The caller may later call `AndroidKernelReports.merge(request, List.of(report1, report2))`
to obtain a `MergedReport` and read `fact(key)`. Its final `DerivedFactResult` is Value,
Missing, Conflict, or Invalid; Value carries the verification level and whether
the request's evidence policy was met. Reports retain provider producer,
terminal state, and sources in order.
It contains no generated source or evidence IDs and no content digests. The
caller ensures that sources submitted together belong to the intended kernel.

The current engine accepts ordinary raw BTF, a caller-provided snapshot of
`/sys/kernel/btf/vmlinux`, and BTF embedded in raw, gzip, or legacy LZ4 ARM64
Image bytes. Android boot v3/v4 may carry any of those Image formats in its
kernel payload. The same `AndroidBtfConversions.fromArm64Image` and `fromAndroidBoot` calls
handle decompression and report the detected format and completed conversion
steps. An AArch64 ELF64 `vmlinux` is accepted through `fromVmlinux`, which
selects its ordinary `.BTF` section. Raw BTF and sysfs BTF use separate methods
and produce the same detected byte format but different source kinds. The
BTF engine resolves member offsets, type sizes, and enum values.

For large BTF scalar or structure layout scans, select the source route explicitly and consume
records during the blocking call. These methods do not return a full BTF table
or a compact report:

```java
AnalysisRequest request = new AnalysisRequest(List.of(
    new FactQuery.TypeSize("task_size", "task_struct",
        new VerificationPolicy.RequireIndependentFamilies(1)),
    new FactQuery.StructLayout("task_layout", "task_struct",
        new VerificationPolicy.RequireIndependentFamilies(1))));
ExtractionOutcome<AnalysisSummary> outcome = KernelBtfConversions.scanFromAndroidBoot(
    request, bootSource, BtfTarget.AARCH64_LE, record -> {
        // Consume tentative candidates and final source, provider, and fact records.
    });
```

`scanFromArm64Image`, `scanFromVmlinux`, and `scanFromSysfsVmlinux` select the
other supported sources; `AndroidBtfConversions` exposes the same methods.
`KernelExtractors.btf().scan` with `BtfInput.Raw` scans standalone raw BTF.
The source-specific scan methods accept member offsets, type sizes, enum values,
and `StructLayout`. A layout arrives as `LayoutCandidateBegin`, nested
`LayoutTypeBegin` / `LayoutMember` / `LayoutTypeEnd` records, then
`LayoutCandidateEnd`. A failed partial tree ends with `LayoutCandidateAbort`.
`LayoutMember.bitOffset` is a precise bit position; callers can convert an
ordinary byte-aligned member with `bitOffset / 8` when `bitWidth == 0` and
`bitOffset % 8 == 0`. The scan does not build a `LayoutType` tree. Compact
`extract`, `BtfReport.layoutOf`, and `scan(BtfInput.Materials)` retain their
existing object model and limits. Candidates are usable only after a completed
outcome and successful source, provider, and fact ends.

The Symbol provider reads System.map and kallsyms text snapshots, ordinary
AArch64 ELF64 `.symtab`, and
structurally unique embedded kallsyms from Android boot v3/v4 or ARM64 Image
(raw, gzip, or legacy LZ4). It reports static, runtime, or `_text` relative
addresses according to the request; it does not infer a KASLR slide. The
A301SO boot image's four
BTF fields and a separate GKI kernel's three raw BTF fields have been checked
against known values. The Pixel_5 AVD live BTF bytes match the BTF extracted
from its installed SDK gzip Image and a test-side legacy LZ4 re-encoding of
that Image; no original vendor LZ4 kernel has been verified. The Android AAR
now packages an internal AArch64 decoder backed by statically linked Capstone
5.0.9; its typed instruction boundary has been checked on an arm64-v8a AVD.
The caller-facing Code provider currently supports raw little-endian Image
and Android boot containers carrying a raw Image for the `SP_EL0` query.
Compressed Images, ELF code, general instruction queries, direct-call queries,
and physical layout are later provider work. The BTF provider
does not parse symbols. Compressed ELF sections remain outside
the current source routes.

The 0.1.0-SNAPSHOT is for local staging. Its incompatible API changes are
listed in the [unreleased 0.x notes](docs/release-notes/unreleased-0.x.md).
Maven Central release and GhostLock integration are later milestones in the
[active plan](docs/plan/kernel-symbol-extractor-plan.md).

## License

Project-owned source and documentation use [Apache License 2.0](LICENSE).
Third-party components retain their own licenses and notices. The Android AAR
contains Capstone's original BSD license text and attribution notice. The
[software-engineering principles](docs/development/软件工程守则.md) are original
project documentation covered by Apache-2.0.
