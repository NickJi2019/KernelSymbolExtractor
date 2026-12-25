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
| `:jvm` | `kernel-symbol-extractor-jvm` | JVM decoder provider with a same-version dependency on the main artifact |

## Consumer requirements

The current 0.x artifacts are staged locally. See the [unreleased changes and
tested environments](docs/release-notes/unreleased-0.x.md#tested-environments)
before migrating an existing caller.

| Caller | What to configure |
|---|---|
| [JVM](samples/java-consumer/build.gradle.kts) | Use Java 17 or later. Resolve the JVM artifact; it brings in the main artifact at the same KSE version and resolves Kotlin standard library transitively. Its bundled decoder supports macOS arm64. |
| [Android](samples/android-consumer/build.gradle.kts) | Declare the Android artifact. It brings in the main artifact at the same version. Use Java 17 compile options and `compileSdk` 37 or later. |

The Android library declares `minSdk` 31. The [AAR's compile SDK requirement](https://developer.android.com/reference/tools/gradle-api/9.3/com/android/build/api/dsl/AarMetadata)
applies to the consuming module at build time. An app can use `compileSdk` 37
and still declare `minSdk` 31, as the Android sample does.
The Android AAR contains only the `arm64-v8a` decoder. The JVM artifact contains
a macOS arm64 dylib; other JVM operating systems and architectures report a
typed native-unavailable result.

## API packages

Public Java types are grouped by caller task. The top-level blocking facades
remain in `io.github.nickji2019.kernelsymbolextractor`.

| Package suffix | Use it for |
|---|---|
| `api` | Shared numeric values, outcomes, exceptions, and producer identity |
| `api.resource` | Artifact sources, bounded bytes, preparation, and owner-backed views |
| `api.fact` | Typed queries, immutable values, reports, and their evidence |
| `api.code` | Instruction records, Code query/rule descriptions, and proof reports |
| `api.btf`, `api.symbol`, `api.devicetree` | Capability-specific materials, selectors, and records |
| `api.provider` | External provider calls and streamed records |
| `api.probe` | Existing probe/recognition request and result contracts |

These packages are part of the same main artifact. `api.internal` is unsupported
implementation glue; `api.id.StableCode` keeps stable diagnostic identifiers.
The package migration changes class names and method binary descriptors; existing
callers must update imports and recompile. See the [migration notes](docs/release-notes/unreleased-0.x.md#public-api-responsibility-packages)
and [source map](docs/reference/module-boundaries.md).

## Direct extraction

Use the blocking `KernelExtractors.extract` methods for a source and typed queries.
The library prepares the source, runs applicable providers, materializes the report,
and closes the leases, scratch storage, and decoders acquired by that call before
returning. The caller continues to own its `ArtifactSource` object. There is no
session object or `close()` obligation on the returned report.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

var prio = FactQuery.memberOffset("task_struct", "prio");
CombinedFactReport report = KernelExtractors.extract(
        KernelSource.androidBoot(bootSource), prio);
if (report.result(prio).usable()) {
    UInt64 offset = report.result(prio).candidates().get(0).value().value();
    // Consume the value under the caller's own schema.
}

// Multiple sources use the same entry point. The caller guarantees they describe
// the same kernel; the library does not infer identity from filenames or hashes.
var size = FactQuery.typeSize("task_struct", ProviderKind.BTF);
var label = FactQuery.symbol("init_task", AddressSpace.RUNTIME_VIRTUAL, ProviderKind.SYMBOL);
var combined = KernelExtractors.extract(List.of(
        KernelSource.sysfsBtf(btfSource, BtfTarget.AARCH64_LE),
        KernelSource.procKallsyms(kallsymsSource)), size, label);
```

A query's provider selection is an allow list and part of its identity. Queries
without an explicit selection allow all applicable providers. A BTF-only query
retains only BTF target evidence and does not acquire a Code coverage obligation.
The default entry point uses the builtin Code rules; BTF success does not stop an
applicable Code rule. With an Image and an applicable rule, a missing decoder or
unresolved function dependency retains available candidates with `complete=false`.
Check `usable()` for each result. An engine-only installation has no native
decoder. Add the same-version JVM artifact on macOS arm64 or the Android
artifact on arm64-v8a; each supplies its own service provider. Installing both
providers in one runtime is reported as an ambiguous backend rather than
selecting one by discovery order.

The builtin catalog contains 15 `task_struct` members: `atomic_flags`, `comm`, `cred`, `normal_prio`, `pi_blocked_on`, `pi_lock`, `pi_top_task`, `pi_waiters`, `pid`, `prio`, `real_cred`, `sched_task_group`, `seccomp`, `tasks`, and `tgid`. Each rule retains its function requirements and specialized proof obligations; an unmatched or incomplete function does not yield a usable offset. The specialized builtin evaluators currently execute on prepared `Arm64Image` views; `ElfCodeRegion` supports caller structural patterns, while builtin ELF binding remains unsupported (`code.builtin_binding_pending`).

The catalog and synthetic checks do not establish support for an arbitrary
kernel. In the [latest recorded real-input run](docs/plan/MASTER-PLAN.md#最新真实输入结论),
only 3 of the 15 member queries were usable; the other 12 remained unavailable.
Eight directly comparable Symbol offsets matched the reference.

Configuration is immutable and separate from inputs. `withCodeRules(rule)` replaces
the builtin rules; `withCodeRules(CodeRules.builtin(), rule)` appends to them;
`withCodeRules()` disables Code rules. Creating a configuration performs no input
or native work and does not require closing it. Each later `extract` call acquires
independent leases.

```java
CodeRule lengthRule = CodeRules.memberOffset("node", "length",
        CodePatterns.returnedLoad("node_length", CodePatterns.argument(0), ScalarWidth.U32));
KernelExtractor configured = KernelExtractors.withCodeRules(CodeRules.builtin(), lengthRule);
var length = FactQuery.memberOffset("node", "length", ProviderKind.ARM64_DISASSEMBLY);
var facts = configured.extract(KernelSource.arm64Image(imageSource), length);
```

`node_length` is a hypothetical getter. The rule author declares its relationship
to the C member; the engine proves the stated instruction/value-flow pattern and
records that caller rule separately from builtin proofs. `returnedLoad` requires
all reachable normal returns to deliver a direct read of the declared width from
the chosen entry object plus an offset. `callArgumentAddress` instead records
matching callee argument addresses at each proven target call. Unknown control or
value flow is incomplete, distinct offsets remain candidates in conflict, and no
member offset is supplied as a constant fallback. Rule observations retain the
typed description, raw/typed sites, explicit Image/ELF mapping, symbol dependencies,
and any specialized builtin relation proof.

Malformed Java inputs throw `ModelConstructionException` before input acquisition.
A completed call returns a report even when individual facts are missing,
unsupported, conflicting, incomplete, or failed. Hard preparation/analysis failures
throw `KernelExtractionException` with typed phase, terminal kind, stable codes,
and the original stage. Cancellation throws `KernelExtractionCancelledException`
and preserves interruption. Cleanup finishes before return; cleanup failure takes
precedence over an ordinary failure and retains it as suppressed evidence. Fatal
VM errors retain their identity after best-effort cleanup. Advanced callers can
continue to use `KernelResources.prepare` and `KernelAnalyzer.analyzePrepared`
with explicit terminal outcomes and caller-owned prepared resource reuse.

Prepared Image resources can include `EmbeddedKallsymsTable` children. Select views
by type rather than assuming `resources().size()==1`. Parent/child selection shares
the located occurrence; separate non-overlapping validated tables participate
independently. Saved `KernelSource.iomem` input produces an `IomemText` byte view;
its range labels alone do not establish a kernel load address.

## Reading a report

The public query contract uses `FactQuery<T>`, `AnalysisRequest`, and typed
`FactResult<T>` values. Direct provider calls return `ProviderFactReport`; the
blocking analyzer and merge return `CombinedFactReport`. Both implement
`FactReport`, which resolves results by query object and exposes the shared
provider/source evidence graph. Reports do not expose parser-specific report
types or string-key fact lookup.

For mixed queries, pass the entire request to the blocking analyzer. This
example uses a synthetic type and label. The caller keeps the prepared
resources open until the call returns.

```java
void inspect(List<? extends KernelResource> resources) {
    var size = FactQuery.typeSize("int");
    var label = FactQuery.symbol("demo_item", AddressSpace.RUNTIME_VIRTUAL);
    var request = AnalysisRequest.of(size, label);
    var outcome = KernelExtractors.analyzer().analyzePrepared(request, resources);
    if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done)) {
        // Handle Rejected, Failed, or Cancelled before reading a report.
        return;
    }
    var report = done.report();
    FactResult<FactValue.OffsetValue> typeResult = report.result(size);
    FactResult<FactValue.AddressValue> labelResult = report.result(label);
    // Check usable() separately for each result before consuming its value.
}
```

Use `KernelExtractors.merge(targetRequest, reports)` for a pure projection of
already-produced `FactReport` values from the same producer. It performs no I/O or
new analysis, matches the target fact and scope, filters target evidence and
execution attempts by provider selection, and recomputes supported verification
policies. It does not invent execution coverage for missing resources or erase a
failed obligation because another call succeeded. Empty or incompatible evidence
returns an incomplete `NO_CANDIDATE` result with the `merge.no_compatible_evidence`
`NO_INPUT` reason. When adopted observations cannot be re-evaluated under a changed
verification policy, the whole merge is rejected with
`merge.verification_unavailable`; it does not return a partial projection.

Check resource attempts during preparation, then fact attempts after analysis.
The Java and Android samples exercise these cases in `verifyMetadataAvailability`
and the malformed-input checks.

| Situation | What to inspect |
|---|---|
| Malformed direct raw BTF | Preparation can return `Ready` with no resources. Check the resource attempt for `BTF_CORRUPT` and `btf.malformed`. |
| No input supplied | The fact attempt is `NO_INPUT` with `analysis.no_input`. |
| Image without a BTF table | The source reports `BTF_ABSENT`. The attempt is `UNAVAILABLE` with `btf.no_table` and the result is incomplete. |
| Type missing from a valid table | The attempt is `MISS` with `btf.not_found`. The result is complete with no candidate. |
| One family when two are required | A complete `VALUE` retains the candidate. Both `policySatisfied()` and `usable()` are false. |

An unrelated query can still succeed. In the samples, a runtime label comes
from the text source alone. The static label has a candidate from System.map,
but the Image also participates and lacks a declared size. That result remains
incomplete even though its candidate satisfies the verification policy.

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
            Arm64Image image = owner.resources().stream()
                    .filter(Arm64Image.class::isInstance).map(Arm64Image.class::cast)
                    .findFirst().orElse(null);
            if (image == null) {
                // Inspect owner.attempts(); Ready may contain no matching resource.
                return;
            }
            ExtractionOutcome<ProviderFactReport> result = KernelExtractors.extractStaticData(
                    request, image, dependencies, textImageOffset);
        }
    }
}
```

## Choosing where the logic belongs

| What changes? | Where it belongs |
|---|---|
| A name, scope or verification policy | Construct another typed query. A single `AnalysisRequest` can contain several queries. |
| How to answer an existing query from a caller-owned input | Supply a `KernelEvidenceProvider<I>` in a `ProviderCall<I>` for that invocation. Its evidence must fit an existing provider kind and report schema. |
| Which results an application accepts or how it stores them | Read the report in the caller and apply the application's policy there. |
| A new kind of fact or value | `FactQuery` and `FactValue` are sealed. Adding a kind requires a library API change. |

The [isolated Java sample](samples/java-consumer/src/main/java/io/github/nickji2019/kernelsymbolextractor/sample/JavaConsumerSmoke.java)
uses a synthetic provider in `verifyExternalProviderAnalyzerContract`.
It requests the sizes of `other_record` and `demo_record` in that order.
The analyzer checks `supports(query, input)` for the planned queries.
Only `demo_record` reaches this provider's `extract`. The combined report
keeps both queries in caller order, with a usable result for `demo_record`
and no candidate for `other_record`.

When the input matches no query, the analyzer skips `extract` and records
`NOT_APPLICABLE` with `analysis.no_matching_query` for that provider.
If the provider returns a report for both queries after receiving only one,
the analyzer rejects it with `provider.report_capability_mismatch`.
Check the [analysis outcome and each result](#reading-a-report) separately.

## Prepared resources

Use the [resource guide](docs/guides/prepared-resources.md) to prepare and reuse
Image, BTF, symbol, ELF, and device-tree views. It covers resource ownership,
selected child bindings, and initialized-object mappings. Keep the prepared owner
open through each blocking call and close it on every exit path.

## Advanced references

- [Code analysis](docs/reference/code-analysis.md): decoder forms, relation-specific
  proof and diagnostic contracts, bounded Android member queries, and local call arguments.
- [PhysicalLayout](docs/reference/physical-layout.md): caller-selected firmware
  regions and independent load/offset results.
- [Module and package boundaries](docs/reference/module-boundaries.md): artifact
  responsibilities, dependency direction, and internal bridge exceptions.
- [Unreleased changes](docs/release-notes/unreleased-0.x.md): API migration and
  verified environments.

### COMM code-member relation

The [COMM reference](docs/reference/code-analysis.md#comm-code-member-relation)
contains the binding requirements, accepted instruction chains, and Java example.

For contributor work, see the [plan index](docs/plan/MASTER-PLAN.md) and
[engineering standards](docs/development/engineering-standards.md).
