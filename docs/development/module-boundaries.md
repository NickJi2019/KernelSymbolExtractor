# Module boundaries

**English** · [简体中文](module-boundaries_ZH.md)

The repository has four Gradle modules. `:engine` contains the Java API and
Kotlin/JVM implementation. `:android` supplies Android-facing entry points and
depends on `:engine`. The standalone Java 17 `:cli` application depends on engine and fixed Jackson Core. It owns JSON documents, file bindings and snapshots; it adds no Maven coordinates and is not included in the AAR.

`:cli-android` packages the shared `:cli` for an API 31+ shell, with a DEX container and launcher. It owns no second document format or execution engine, does not depend on the Android facade and publishes no Maven artifact.

```mermaid
flowchart TD
    Android[Android application] --> Facade[Android facade]
    Facade --> Engine[Engine]
    JVM[Java or Kotlin/JVM application] --> Engine
    Shell[Android shell distribution] --> CLI[CLI JSON and file owner]
    CLI --> Engine
    Engine --> Run[ExtractionExecution]
    Run --> Prepare[Bounded independent source preparation]
    Run --> Progress[Read-only progress snapshots]
    Prepare --> Providers[Metadata and Code providers]
    Providers --> Ledger[Coordinator-only evidence ledger]
    Ledger --> Cleanup[Join workers and release resources]
    Cleanup --> Report[Terminal typed report]
    Report --> Select[Optional output selection]
    Report --> CLI
    Select --> CLI
```

Synchronous and asynchronous extraction share `ExtractionExecution`. It limits concurrent
source groups and provides [read-only progress snapshots](../guides/async-extraction.md).
Each worker borrows and returns its own views. Only the coordinator records evidence.
It publishes the outcome after all workers exit and cleanup finishes.

| Responsibility                          | Entry point or module                              |
|-----------------------------------------|----------------------------------------------------|
| Select sources and obtain bounded views | `api.resource`, `KernelResources` in `:engine`     |
| Describe a question and inspect answers | `api.fact`, `FactQuery`, `FactReport` in `:engine` |
| Run or combine requests                 | `KernelExtractors` in `:engine`                    |
| Read progress, cancel and wait for results | `api.execution.ExtractionTask` in `:engine` |
| Read selected input incrementally       | `KernelScan` in `:engine`                          |
| Supply a provider                       | `api.provider` in `:engine`                        |
| Expose the API to Android callers       | `:android`                                         |
| Project output and retain raw evidence | `FactReport.output`, `api.fact` in `:engine` |
| JSON documents, file binding and commands | `:cli` |

Providers interpret input bytes and supply evidence. Report assembly groups
candidates and records disagreements. Applications decide whether to use and
store a result. Keep format parsing in the relevant provider and share
container handling through resource preparation.

Direct extraction manages temporary resources. Callers who explicitly prepare
resources own their lifetime. [Examples](../guides/prepared-resources.md)
show where to close them.

## Where should a change go?

| Change                                   | Owner                          | Dependency direction                                   |
|------------------------------------------|--------------------------------|--------------------------------------------------------|
| Query, value, or result contract         | `:engine`, `api.fact`          | Keep platform types out of public signatures.          |
| Source declaration and resource lifetime | `:engine`, `api.resource`      | Share preparation across providers.                    |
| Format interpretation                    | Relevant provider in `:engine` | Consume prepared views and return evidence.            |
| Android entry point or packaging         | `:android`                     | Depend on `:engine`; keep Android types in the facade. |

## Code integration (1.1.0)

`api.code` defines immutable rules, targets, semantic proofs and witness selections.
`api.code.dsl` builds the same rule tree from Kotlin. `api.fact` matches targets in the query's
scope and links rules to supporting facts through `CodeRuleObservation`. Evidence construction
checks the kind and witness indexes. Report assembly checks the value, the exact set of
witnesses and the source association.

```text
api.code.dsl -> api.code <- api.fact
```

The diagram shows direct dependencies only. An indirect path from `api.code` to `api.fact`
remains through `api.resource`.

`KernelExtractor` holds configuration; `KernelAnalyzer` uses the existing
prepare/borrow/ledger flow. `internal.provider.code` owns relation evaluation and per-call word/lift caches,
depending only on the neutral `internal.decoder.Aarch64Decoder` SPI. Observations enter the existing
`ObservationBatch`, `FactGraph` and reconciliation flow; `EvidenceIndependence` owns support grouping.

`CodeRules.builtin()` retains the built-in catalog entry point and currently returns an empty set. `samples/code-rules` owns the PRIO/PID/TGID Java and JSON examples, explicitly supplied by callers. These Android 5.10 ARM64 examples have not been broadly validated and remain outside builtin.
Model and DSL tests follow their API packages. Provider tests live in
`internal.provider.code`, backend and packaging tests in `internal.decoder.sleigh`,
and shared fixtures in the test-only `testing` package.

```mermaid
flowchart LR
    Provider[internal.provider.code] --> SPI[internal.decoder]
    Adapter[decoder.sleigh] --> SPI
    Adapter --> Vendor[sleigh.vendor]
    Adapter --> Support[sleigh.support]
    Vendor --> Support
```

The production SLEIGH adapter lives in `internal.decoder.sleigh` and uses a private Java runtime.
The Ghidra-derived sources live in `engine/src/sleigh/java`, already under a private KSE namespace,
and compile with the ordinary Java task. The validated SLA and upstream notices are static resources.
Android reuses the engine JAR through its same-version Maven dependency. No runtime native library,
NDK or ABI filter is required. Every decoder owns one thread-confined Java runtime, closed before
its borrowed input is released. The former download, trimming, relocation and JNI oracle build
scripts are retired. See [source provenance](../../engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md)
and [T2 in the master plan](../plan/MASTER-PLAN.md).
See the [rule guide](../guides/code-rules.md) for authoring and verification.

`FactReport.output` is an opt-in pure projection. `OutputSelector` shares the existing independence grouping owner and only selects original ordinary candidates. It preserves the raw report and uses the separate `CONFLICT_WITH_USABLE_VALUE` output state. The CLI uses allowlisted public accessors without importing engine internals or repeating the voting algorithm. See the [CLI/output guide](../guides/cli.md).

## API compatibility

The 1.0.0 baseline covers documented Java entry points, immutable object models and Kotlin DSL public methods, including `ScopedExpr` and builders. Packages containing `internal`, `@InternalEngineApi`, `@hidden` internal bridges and generated Kotlin `internal` entry points are excluded, even when JVM visibility permits access.

Within 1.x, preserve source/binary compatibility and existing semantics. Record components and constructor descriptors, sealed permitted subclasses, enum sets, public constructor acceptance ranges and rejection semantics are part of this contract. Changing a record shape or adding a node/enum that breaks exhaustive caller dispatch requires a new major version. Compatible overloads, factories and new target rules can be minor releases. Previously valid handwritten ASTs or report objects must not become invalid through a silent tightening of constructor bounds.

Runtime search budgets, backend details and caches are implementation details. Budget exhaustion must remain a named incomplete outcome, never a false success. Reports are in-process objects, not a persistence protocol: proof lists need not be byte-identical across versions, but their documented meaning and completeness remain stable. Callers own serialization and source consistency.

The [1.0.0 notes](../release-notes/1.0.0.md) describe the migration from 0.1.0. Binary compatibility across historical 0.x versions was not guaranteed.

The 1.1.0 JDK input migration breaks the previous input API; see the [1.1.0 migration table](../release-notes/1.1.0.md#compatibility-and-migration).
