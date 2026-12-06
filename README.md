# Kernel Symbol Extractor

Kernel Symbol Extractor is a Java object API with a Kotlin/JVM engine. Callers
provide artifact objects and typed queries; the library returns immutable Java
results. Callers own serialization, persistence, and any profile projection.
There is no CLI.

The Maven group is `io.github.nickji2019`.

| Module | Artifact | Role |
|---|---|---|
| `:api` | `kernel-symbol-extractor` | Java request, input, and result objects |
| `:engine` | `kernel-symbol-extractor-engine` | Blocking provider execution and stateless merge |
| `:android` | `kernel-symbol-extractor-android` | Android facade with same-version engine and API dependencies |

The public query contract uses `FactQuery<T>`, `AnalysisRequest`, and typed
`FactResult<T>` values. Direct provider calls return `ProviderFactReport`; the
blocking analyzer and merge return `CombinedFactReport`. Both implement
`FactReport`, which resolves results by query object and exposes the shared
provider/source evidence graph. Reports do not expose parser-specific report
types or string-key fact lookup.

```java
FactQuery.MemberOffset offset = FactQuery.memberOffset("cred", List.of("usage"),
    new VerificationPolicy.RequireIndependentFamilies(1));
FactQuery.SymbolLookup initCred = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE,
    new VerificationPolicy.RequireIndependentFamilies(1));
AnalysisRequest request = AnalysisRequest.of(offset, initCred);

BtfMaterial material = /* prepare BTF using KernelBtfConversions */;
ArtifactSource boot = /* caller-owned Android boot source */;
var outcome = AndroidKernelExtractors.analyzer().analyze(request, List.of(
    new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
    new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot))));
if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
    FactReport report = done.report();
    FactResult<FactValue.OffsetValue> usage = report.result(offset);
    if (usage.usable()) {
        UInt64 byteOffset = usage.candidates().get(0).value().value();
        // The caller chooses whether and how to project this fact.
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

Android callers can explicitly prepare BTF with `AndroidBtfConversions`, use
`AndroidBtfProvider` and `AndroidSymbolProvider` for direct queries, or pass
typed `KernelInput` roots to `AndroidKernelExtractors.analyzer().analyze(...)`.
The public engine entry points are `KernelExtractors.btf()`, `.symbols()`,
`.staticData()`, `.analyzer()`, and `.merge()`. An external provider can be
supplied directly by a caller; the analyzer validates that it declares support
for each requested query and rejects undeclared candidate results.

For large symbol or BTF scans, the blocking scan APIs stream provisional records
to a caller-owned sink. A record is usable only after the complete outcome and
its source, provider, and fact terminal states confirm completion. Android code
scanning uses `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` and reports raw words plus typed decoder outcomes; consumers
own instruction interpretation.

The engine handles raw BTF, sysfs BTF snapshots, BTF embedded in supported ARM64
Image formats, ELF `vmlinux` BTF, symbol maps/text, ELF symbol tables, Android
boot images, and the currently implemented static-data facts. Input preparation
and source identity remain caller responsibilities. This repository does not
currently claim FDT/DTBO orchestration, physical-layout extraction, `.ko` parsing,
or filesystem/container unpacking.

For development and verification commands, see
[`docs/plan/MASTER-PLAN.md`](docs/plan/MASTER-PLAN.md) and
[`docs/development/engineering-standards.md`](docs/development/engineering-standards.md).
