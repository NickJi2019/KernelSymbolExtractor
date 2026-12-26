# Module boundaries

**English** · [简体中文](module-boundaries_ZH.md)

The repository has three Gradle modules. `:engine` contains the Java API and
Kotlin/JVM implementation. `:android` supplies Android-facing entry points and
depends on `:engine`. The standalone Java 17 `:cli` application depends on engine and fixed Jackson Core. It owns JSON documents, file bindings and snapshots; it adds no Maven coordinates and is not included in the AAR.

```mermaid
flowchart TD
    Android[Android application] --> Facade[Android facade]
    Facade --> Engine[Engine]
    JVM[Java or Kotlin/JVM application] --> Engine
    CLI[CLI JSON and file owner] --> Engine
    Engine --> Prepare[Prepare source views]
    Prepare --> Providers[Read metadata]
    Providers --> Report[Typed report]
    Report --> Select[Optional output selection]
    Report --> CLI
    Select --> CLI
```

| Responsibility                          | Entry point or module                              |
|-----------------------------------------|----------------------------------------------------|
| Select sources and obtain bounded views | `api.resource`, `KernelResources` in `:engine`     |
| Describe a question and inspect answers | `api.fact`, `FactQuery`, `FactReport` in `:engine` |
| Run or combine requests                 | `KernelExtractors` in `:engine`                    |
| Read selected input incrementally       | `KernelScan` in `:engine`                          |
| Supply a provider                       | `api.provider` in `:engine`                        |
| Expose the API to Android callers       | `:android`                                         |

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

## Code integration on this branch (unreleased)

`api.code` owns immutable Java rules and evidence. `api.code.dsl` supplies Kotlin authoring scopes,
then freezes the same AST. `KernelExtractor` holds configuration; `KernelAnalyzer` uses the existing
prepare/borrow/ledger flow. `internal.provider.code` owns relation evaluation and per-call word/lift caches,
depending only on the neutral `internal.bridge.Aarch64Decoder` SPI. Observations enter the existing
`ObservationBatch`, `FactGraph` and reconciliation flow; `EvidenceIndependence` owns support grouping.

The production SLEIGH adapter lives in `engine/internal/sleigh` and uses a private Java runtime.
`engine/sleigh.gradle.kts` owns the fixed source and SLA; `engine/sleigh-java.gradle.kts` compiles,
shrinks and relocates the runtime into the ordinary engine JAR. Android reuses that JAR through its
same-version Maven dependency. No runtime native library, NDK or ABI filter is required.
Every decoder owns one thread-confined Java runtime, closed before its borrowed input is released.
`src/sleighOracle` is an explicit JNI differential-test oracle, excluded from published artifacts.
The current packaging and acceptance boundary is [J2 in the master plan](../plan/MASTER-PLAN.md).
See the [rule guide](../guides/code-rules.md) for authoring and verification.

`FactReport.output` is an opt-in pure projection. `OutputSelector` shares the existing independence grouping owner and only selects original ordinary candidates. It preserves the raw report and uses the separate `CONFLICT_WITH_USABLE_VALUE` output state. The CLI uses allowlisted public accessors without importing engine internals or repeating the voting algorithm. See the [CLI/output guide](../guides/cli.md).

## API compatibility

The 1.0.0 baseline covers documented Java entry points, immutable object models and Kotlin DSL public methods, including `ScopedExpr` and builders. Packages containing `internal`, `@InternalEngineApi`, `@hidden` internal bridges and generated Kotlin `internal` entry points are excluded, even when JVM visibility permits access.

Within 1.x, preserve source/binary compatibility and existing semantics. Record components and constructor descriptors, sealed permitted subclasses, enum sets, public constructor acceptance ranges and rejection semantics are part of this contract. Changing a record shape or adding a node/enum that breaks exhaustive caller dispatch requires a new major version. Compatible overloads, factories and new target rules can be minor releases. Previously valid handwritten ASTs or report objects must not become invalid through a silent tightening of constructor bounds.

Runtime search budgets, backend details and caches are implementation details. Budget exhaustion must remain a named incomplete outcome, never a false success. Reports are in-process objects, not a persistence protocol: proof lists need not be byte-identical across versions, but their documented meaning and completeness remain stable. Callers own serialization and source consistency.

The [1.0.0 notes](../release-notes/1.0.0.md) describe the migration from 0.1.0. Binary compatibility across historical 0.x versions was not guaranteed.
