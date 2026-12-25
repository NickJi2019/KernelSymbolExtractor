# Module and package boundaries

This is a map of the current source and publication responsibilities. The API
package migration changes qualified class names within the same engine artifact;
it does not add an artifact or define a new extension API.

## Modules and published artifacts

The root [settings](../../settings.gradle.kts) include `:engine`, `:android`,
and `:jvm`. The root build coordinates publication and verification; it is not
a consumer library. Both samples are isolated consumer projects.

```mermaid
flowchart LR
    JVM[Java consumer] --> E[":engine · kernel-symbol-extractor"]
    JVM --> J[":jvm · kernel-symbol-extractor-jvm"]
    App[Android consumer] --> A[":android · kernel-symbol-extractor-android"]
    J -->|"api dependency · same version"| E
    A -->|"api dependency · same version"| E
    A --> N["arm64-v8a JNI / Capstone"]
    J --> M["macOS arm64 JNI / Capstone"]
```

| Owner | Responsibility | Boundary |
|---|---|---|
| `engine/src/main/java` | Blocking entry points and Java input/query/report contracts; Java implementation helpers | Public entry points use Java objects. Internal helpers are not consumer extension points. |
| `engine/src/main/kotlin` | Preparation, parsers, provider execution, evidence reconciliation and implementation bridges | Generic execution depends on neutral decoder interfaces, not Android or Capstone types. |
| `android/src/main/java` | Android facades and native decoder adapter | Depends on the engine through `api(project(":engine"))`; the engine has no Gradle dependency on Android. |
| `decoder-shared/src/main` | One Capstone JNI decoder, C++ implementation, source pin, and third-party legal files compiled by both platform wrappers | Shared wire and native handle behavior has one source owner; this directory is not a published module. |
| `android/src/main/java/.../android/internal` | Android factory and `System.loadLibrary` owner | Android supplies the arm64-v8a DSO from the Android AAR. |
| `jvm/src/main/java/.../jvm/internal` | JVM factory and fixed classpath-resource loader | The JVM artifact supplies only the macOS arm64 dylib; unsupported OS/architecture returns a typed failure. |
| `samples/java-consumer`, `samples/android-consumer` | Public caller examples and isolated artifact verification | They consume staged Maven artifacts rather than copying engine source. |

The engine uses Kotlin and targets Java 17 bytecode; consumers resolve the Kotlin
standard library transitively. The Android artifact packages only `arm64-v8a`.
The JVM artifact packages only macOS arm64. An engine-only installation has no
bundled production decoder.
The exact build and environment requirements are in the
[consumer requirements](../../README.md#consumer-requirements).

## Source directories

The main artifact keeps Java contracts and Kotlin implementations in the same
Gradle module. Package directories express the responsibility of the code they
contain. The API responsibility packages below replace the former flat type
names inside the existing engine artifact.

```text
engine/src/main/
  java/io/github/nickji2019/kernelsymbolextractor/
    KernelExtractors.java, KernelResources.java, KernelAnalyzer.java, KernelScan.java
    api/                       shared numeric values, outcomes, exceptions, build identity
      resource/                artifact input, preparation, owner-backed views
      fact/                    queries, values, reports, evidence and graph validation
      code/                    instruction/rule/proof contracts
      btf/, symbol/, devicetree/ capability-specific materials and selectors
      provider/, probe/        provider SPI/streaming and existing probe contracts
      id/, internal/           stable identifiers and same-version validation
    internal/
      provider/code/           CodeRuleCoordinator
      provider/devicetree/     PreparedDeviceTreeProvider
      provider/physical/       PhysicalLayoutProvider
      provider/btf/            LayoutTokenStore
      reconcile/               FactTargetProjection
      session/                 observation transport, dependency graph, outcome transport
      bridge/                  same-version neutral decoder and engine contracts
  kotlin/io/github/nickji2019/kernelsymbolextractor/internal/
    input/                     root classification and preparation orchestration
      image/                   neutral Image slicing, decompression, scratch ownership
      elf/                     section directory and BTF/section resource selection
      fdt/                     FDT grammar/header validation and container discovery
      symbol/                  symbol records, text syntax, ELF and kallsyms parsing
    format/elf/                pure ByteBuffer section representation and geometry
    provider/
      btf/                     typed BTF querying, layouts and evidence
      symbol/                  query selection, scans and report observations
      code/                    bounded instruction/control/value-flow and rule proofs
      devicetree/              overlay/schema interpretation and scan observations
      physical/                firmware MemoryMap interpretation
      staticdata/              initialized-object interpretation
    session/, reconcile/, identity/, bridge/
android/src/main/
  java/io/github/nickji2019/kernelsymbolextractor/android/
    internal/                  Android service factory and native loader
  resources/META-INF/services/ Android decoder service registration
decoder-shared/src/main/
  java/.../internal/decoder/   shared Capstone JNI declarations and wire adapter
  cpp/                         JNI integration, pinned vendor archive and CMake
  resources/third-party/       Capstone legal files
jvm/src/main/
  java/.../jvm/internal/       JVM service factory and native resource loader
  resources/META-INF/services/ JVM decoder service registration
jvm/build/generated/native-resources/
  META-INF/native/macos-aarch64/  generated dylib packaged in the JVM artifact
engine/src/test/
  java/ and kotlin/            dedicated tests mirror their implementation packages
samples/                       public, isolated consumer examples and tests
docs/
  guides/, reference/, release-notes/, development/, analysis/, plan/, testing/
```

`KernelAnalyzer` retains request admission, owner borrowing, provider scheduling,
and final ledger assembly. `PreparedDeviceTreeProvider` owns selected FDT loading,
overlay observations and device-tree fact entries. `PhysicalLayoutProvider`
derives firmware-region facts from those completed property observations. The
same call passes its existing borrow, checkpoint, composition map and original
identity ClassLoader to these implementations; extraction does not add resource
acquisition or a second cleanup owner.

```mermaid
flowchart LR
    A[KernelAnalyzer] --> D[PreparedDeviceTreeProvider]
    A --> P[PhysicalLayoutProvider]
    D --> F[input.fdt grammar and selected views]
    D --> O[DeviceTree observations and composition]
    P --> O
    A --> C[CodeRuleCoordinator]
    C --> I[input.symbol and prepared Image views]
    A --> L[session observation ledger]
```

FDT grammar, span/slice bounds, vendor_boot/DTBO/ELF discovery and preparation
belong to `input.fdt`; they do not depend on a provider. `FdtValues` and
`OverlayComposer` interpret the selected tree for provider results. Symbol source
records and located kallsyms metadata likewise belong to `input.symbol`, while
provider selection, evidence and terminal reports belong to `provider.symbol`.
This split keeps preparation independent of fact execution.

`KernelImageAccess`, `PreparedImageAccess`, `OwnedPreparedImageAccess` and
`PreparedKernelImage` name resources used by both Symbol and StaticData. The
rename does not change diagnostic codes, reads, budgets or failure precedence.
`CodeImageAccess` remains in `provider.code`: its Code-specific acceptance and
coordinate mapping are policy, not interchangeable preparation rules.

The pure `ElfSectionCodec` leaf has no source reader or provider dependency.
`input.elf` owns the I/O-backed directory and selectors. Existing `input`/`session`
reader/error coupling remains; this map does not claim that every package forms
a DAG. Production input implementations do not import provider implementations.
A parser integration test may explicitly consume provider schema interpretation
without adding that dependency to production input code.

The retired root `api/` was not a configured Gradle module. Historical test/report
outputs and the stale `engine/bin` snapshot were retained in persistent cleanup
evidence before removing those obsolete directories.

## Packages and access

All prefixes below are relative to `io.github.nickji2019.kernelsymbolextractor`.

| Package | Role |
|---|---|
| Root package | Consumer entry points such as `KernelExtractors`, `KernelResources`, and `KernelScan`. |
| `api` | Shared numeric values, generic terminal outcomes, exceptions and producer identity. |
| `api.resource` | Sources, bounded reads, preparation and the complete owner-backed sealed resource family. |
| `api.fact` | Query/value/report/evidence families, including layout and initialized values and their package-private graph helpers. |
| `api.code` | Code instruction, rule, bounded query and proof descriptions; no native implementation types. |
| `api.btf`, `api.symbol`, `api.devicetree` | Detached capability-specific material, selector and record contracts. |
| `api.provider`, `api.probe` | External provider/stream contracts and existing probe/recognition contracts. |
| `api.id` | Stable diagnostic identifiers. |
| `api.internal` | Request/report validation and pure semantic helpers shared by Java facades and the Kotlin implementation. JVM visibility permits those calls; this is not a supported caller API. |
| `internal.input` and its `image`, `elf`, `fdt`, `symbol` packages | Caller-selected source preparation, container/record parsing and bounded views; no provider execution dependency. |
| `internal.format.elf` | Pure section-byte representation and unsigned/range geometry. |
| `internal.provider.btf`, `symbol`, `code`, `devicetree`, `physical`, `staticdata` | Capability-specific query execution, evidence and terminal observations. |
| `internal.session` | Call-owned resources, dependency ledger, observation batches and existing exception/outcome transport. |
| `internal.reconcile` | Evidence reconciliation and pure target-query projection. |
| `internal.identity` | Build identity lookup; prepared providers use the analyzer's existing ClassLoader argument. |
| `internal.bridge` | Engine entry bridges and neutral decoder contracts needed across language or artifact boundaries. |
| `android` | Public Android facade methods. |
| `android.internal` | Native decoder and service factory implementation. |

Package names communicate ownership; Java `public` and Kotlin JVM visibility do
not themselves make every packaged class a supported consumer API. Conversely,
the approved API package migration changes qualified class names, nested binary
names, and facade parameter/return descriptors. Callers update imports and
recompile; this is an incompatible 0.x change documented in the
[release notes](../release-notes/unreleased-0.x.md#public-api-responsibility-packages).

`api` remains a package inside the engine, not another published artifact. The
build may assemble a temporary `api-classes.jar` for `jdeps` verification; that
file is not a published API classifier or a third consumer dependency.

`BtfDataFillBridge` remains beside the public BTF data model because it needs
package access to its construction machinery. Moving it into `api.internal`
would require an additional cross-package construction seam; this batch preserves
that narrow exception rather than exposing more implementation access solely
to make package names uniform.

`ObservationBatch` now lives in `internal.session`; its constructor is visible
only as same-version internal glue used by facades and providers. The generic
Code scheduler and pure report projector live under their actual implementation
owners. The existing analyzer outcome exception and resource/cancellation factory
bodies share one session owner. These internal visibility changes do not add a
supported consumer extension API. The later public-package batch retains facade
method behavior while deliberately migrating public model qualified names.

The resource sealed family and its owner/access seam stay together in
`api.resource`; report/evidence sealed families stay in `api.fact`; the CodeRule
family stays in `api.code`. ModelSupport is JVM-public and `@hidden` solely for
cross-package construction validation. Its checkpoint overload and MergeCheckpoint
remain package-private. Other graph helpers retain package-private access beside
their complete object family.

These are responsibility packages, not independently released modules. Existing
fact/Code proof dependencies, Symbol evidence references, prepared locator evidence,
and validator/domain mutual references remain in the same versioned object model;
the package tree does not assert a strict dependency DAG.

## Same-version adapter exception

Android and JVM call the engine's implementation bridge and each supply one
`Aarch64Decoder.Factory` through its own `META-INF/services` descriptor. The service
factory must be JVM-visible and constructible by `ServiceLoader`; making it
package-private would break discovery. Engine selection is lazy and call-scoped:
no factory is an unavailable backend, multiple factories are ambiguous, and
service configuration failures are reported explicitly. This does not introduce
a Gradle dependency from engine to Android.

`AndroidDecoderFactory` and `JvmDecoderFactory` are public so service discovery
can construct them; they are not caller-facing APIs. The shared Capstone class
exposes only its hidden same-version `open()` entry across package boundaries.

The adapter and engine are released at the same version. This internal bridge is
not a general promise of compatibility with independently versioned third-party
native backends. Its current source is the
[decoder contract](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/internal/bridge/Aarch64Decoder.java)
and [discovery implementation](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/internal/bridge/Aarch64DecoderDiscovery.java).

## Why these boundaries

[Parnas](https://www.cs.lafayette.edu/~gexia/cs301/resources/parnas.html) treats a
module as an assignment of responsibility and recommends hiding changeable
decisions. Here the format parsers and native adapter hide their representations;
a new directory for every execution step would not establish that property.
[Android API guidance](https://source.android.com/docs/setup/contribute/api-guidelines)
and [Google Java Style](https://google.github.io/styleguide/javaguide.html) inform
public usability and naming. They do not require another Maven module for every
package or a breaking public package migration for visual symmetry.

Native Java libraries make different delivery tradeoffs:
[LWJGL](https://github.com/LWJGL/lwjgl3) offers selectable bindings and natives,
[JavaCPP presets](https://github.com/bytedeco/javacpp-presets) provide platform
artifacts, while [sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) assembles
native libraries into one JAR. KSE currently has one Android ABI and one JVM
platform target. These examples support documenting those fixed artifacts; they
do not justify a configurable platform/classifier matrix. No dependency on
those projects is added.

The documentation split follows [Diátaxis](https://diataxis.fr/): the README
provides the first call, the [resource guide](../guides/prepared-resources.md)
helps complete a resource-reuse task, and reference pages describe contracts.
[Google review guidance](https://google.github.io/eng-practices/review/reviewer/looking-for.html),
its [review standard](https://google.github.io/eng-practices/review/reviewer/standard.html)
and [small changes guidance](https://google.github.io/eng-practices/review/developer/small-cls.html)
support keeping internal responsibility refactoring separate from public-package or native
publication redesign.
