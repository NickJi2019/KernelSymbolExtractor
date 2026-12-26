# Module boundaries

**English** · [简体中文](module-boundaries_ZH.md)

The repository has two Gradle modules. `:engine` contains the Java API and
Kotlin/JVM implementation. `:android` supplies Android-facing entry points and
depends on `:engine`.

```mermaid
flowchart TD
    Android[Android application] --> Facade[Android facade]
    Facade --> Engine[Engine]
    JVM[Java or Kotlin/JVM application] --> Engine
    Engine --> Prepare[Prepare source views]
    Prepare --> Providers[Read metadata]
    Providers --> Report[Typed report]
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

The production SLEIGH adapter lives in `engine/internal/sleigh`, with JNI in `engine/src/main/cpp`.
`engine/sleigh.gradle.kts` owns the fixed source, SLA, host native and service packaging. The Android
AAR builds arm64-v8a native code from the same JNI and reuses the engine service. There is no new
module or second adapter; `sleighTest` only decorates production code for fault injection. Native contexts
close before resource borrows end; the VM library belongs to the classloader. The authoritative diagram
and platform boundary remain in the [Code design](../plan/code-provider-design.md#m4-正式后端装载与平台打包).
See the [rule guide](../guides/code-rules.md) for authoring and verification.

## API compatibility

For `0.x` versions, use documented public entry points and recompile when
upgrading. Treat packages containing `internal` as implementation details even
when Java visibility permits access. Binary compatibility across `0.x`
versions is not guaranteed.
