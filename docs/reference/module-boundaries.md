# Module and package boundaries

This is a map of the current source and publication responsibilities. It does not
add an artifact, relocate public types, or define a new extension API.

## Modules and published artifacts

The root [settings](../../settings.gradle.kts) include `:engine` and `:android`.
The root build coordinates publication and verification; it is not a third
consumer library. Both samples are isolated consumer projects.

```mermaid
flowchart LR
    JVM[Java consumer] --> E[":engine · kernel-symbol-extractor"]
    App[Android consumer] --> A[":android · kernel-symbol-extractor-android"]
    A -->|"api dependency · same version"| E
    A --> N["arm64-v8a JNI / Capstone"]
```

| Owner | Responsibility | Boundary |
|---|---|---|
| `engine/src/main/java` | Blocking entry points and Java input/query/report contracts; Java implementation helpers | Public entry points use Java objects. Internal helpers are not consumer extension points. |
| `engine/src/main/kotlin` | Preparation, parsers, provider execution, evidence reconciliation and implementation bridges | Generic execution depends on neutral decoder interfaces, not Android or Capstone types. |
| `android/src/main/java` | Android facades and native decoder adapter | Depends on the engine through `api(project(":engine"))`; the engine has no Gradle dependency on Android. |
| `android/src/main/cpp` | JNI ownership and Capstone integration | Native handles and vendor detail stay behind the adapter. |
| `samples/java-consumer`, `samples/android-consumer` | Public caller examples and isolated artifact verification | They consume staged Maven artifacts rather than copying engine source. |

The engine uses Kotlin and targets Java 17 bytecode; consumers resolve the Kotlin
standard library transitively. The Android artifact packages only `arm64-v8a`.
An engine-only JVM installation currently has no bundled production decoder.
The exact build and environment requirements are in the
[consumer requirements](../../README.md#consumer-requirements).

## Source directories

```text
engine/src/main/
  java/io/github/nickji2019/kernelsymbolextractor/
    KernelExtractors.java, KernelResources.java, KernelScan.java, ...
    api/                  Java contracts and their package-access helpers
      id/                 stable identifiers
      internal/           shared contract validation implementation
    internal/             Java implementation bridges and call-scoped helpers
  kotlin/io/github/nickji2019/kernelsymbolextractor/internal/
    input/                resource preparation and format-specific selection
      elf/                shared ELF section representation and byte geometry
    btf/, symbol/         format facts and scans
    code/                 bounded instruction and relation analysis
    devicetree/           FDT/container validation, selection, and overlays
    staticdata/, physical/  initialized-object and firmware-region analysis
    session/, reconcile/, identity/, bridge/
android/src/main/
  java/io/github/nickji2019/kernelsymbolextractor/android/
    internal/             decoder service factory and native adapter
  cpp/                    JNI integration and pinned vendor source archive
  resources/META-INF/services/  decoder service registration
docs/
  guides/, reference/, release-notes/
  development/, analysis/, plan/, testing/
```

The ELF change removes the Symbol parser's dependency on BTF selection merely
to decode a section header. `ElfSectionCodec` owns the exact shared byte helpers;
`ElfBtfLocator` retains BTF selection and bounded I/O. `ElfSectionDirectory`
remains in `input` because it uses call-scoped readers. `ElfFdtLocator` stays in
`devicetree` with the FDT spans, validation and error types it serves. Moving all
files whose names start with `Elf` would blur those responsibilities.

The retired root `api/` was not configured as a Gradle module. Its historical
test results and reports, and the stale `engine/bin` snapshot, were relocated
with matching file hashes into persistent cleanup evidence before removing the
obsolete directories. Current source remains under the two configured modules.

## Packages and access

All prefixes below are relative to `io.github.nickji2019.kernelsymbolextractor`.

| Package | Role |
|---|---|
| Root package | Consumer entry points such as `KernelExtractors`, `KernelResources`, and `KernelScan`. |
| `api`, `api.id` | Public Java models, provider contracts, typed evidence and identifiers. Package-private helpers may live beside the types they validate. |
| `api.internal` | Request/report validation and pure semantic helpers shared by Java facades and the Kotlin implementation. JVM visibility permits those calls; this is not a supported caller API. |
| `internal.input`, `internal.btf`, `internal.symbol`, `internal.devicetree`, `internal.code`, `internal.staticdata`, `internal.physical` | Format and analysis implementations, grouped by the decisions and data they own. |
| `internal.session`, `internal.reconcile`, `internal.identity` | Call-scoped orchestration, report projection and build identity. |
| `internal.input.elf` | Pure ByteBuffer-based ELF section decoding and geometry shared by BTF and Symbol parsing; no reader, source, or fact-selection dependency. |
| `internal.bridge` | Engine entry bridges and neutral decoder contracts needed across language or artifact boundaries. |
| `android` | Public Android facade methods. |
| `android.internal` | Native decoder and service factory implementation. |

Package names communicate ownership; Java `public` and Kotlin JVM visibility do
not themselves make every packaged class a supported consumer API. Conversely,
moving an existing public model into a new package changes its qualified name
and binary references. Such moves require their own compatibility decision.

`api` remains a package inside the engine, not another published artifact. The
build may assemble a temporary `api-classes.jar` for `jdeps` verification; that
file is not a published API classifier or a third consumer dependency.

`BtfDataFillBridge` remains beside the public BTF data model because it needs
package access to its construction machinery. Moving it into `api.internal`
would require an additional cross-package construction seam; this batch preserves
that narrow exception rather than exposing more implementation access solely
to make package names uniform.

`ObservationBatch` and package-access scan helpers likewise stay with the model
or facade they construct or invoke. Moving them would add access seams without
removing a dependency. Public-package redistribution is deferred until a concrete
caller or compatibility need justifies it; the current cleanup corrects API
documentation boundaries.

## Same-version adapter exception

Android calls the engine's implementation bridge and supplies an
`Aarch64Decoder.Factory` through a `META-INF/services` descriptor. The service
factory must be JVM-visible and constructible by `ServiceLoader`; making it
package-private would break discovery. Engine selection is lazy and call-scoped:
no factory is an unavailable backend, multiple factories are ambiguous, and
service configuration failures are reported explicitly. This does not introduce
a Gradle dependency from engine to Android.

`AndroidDecoderFactory` is public so service discovery can construct it; it is
not a caller-facing API.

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
native libraries into one JAR. KSE currently has one Android native target and an
existing platform artifact. These examples support documenting that choice;
they do not justify adding a platform/classifier matrix before another backend
exists. No dependency on those projects is added.

The documentation split follows [Diátaxis](https://diataxis.fr/): the README
provides the first call, the [resource guide](../guides/prepared-resources.md)
helps complete a resource-reuse task, and reference pages describe contracts.
[Google review guidance](https://google.github.io/eng-practices/review/reviewer/looking-for.html),
its [review standard](https://google.github.io/eng-practices/review/reviewer/standard.html)
and [small changes guidance](https://google.github.io/eng-practices/review/developer/small-cls.html)
support keeping documentation cleanup separate from public-package or native
publication redesign.
