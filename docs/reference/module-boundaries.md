# How the library fits together

The main library supplies the Java API and Kotlin/JVM implementation. The
Android facade uses the same engine. This diagram covers the non-Code release target.

```mermaid
flowchart TD
    Android[Android app] --> Facade[Android facade]
    JVM[Java or Kotlin application] --> Engine[Main library]
    Facade --> Engine
    Engine --> Prepare[Prepare source views]
    Prepare --> Providers[Read metadata]
    Providers --> Report[Typed report]
```

| Responsibility | Entry point |
|---|---|
| Select sources and obtain bounded views | `api.resource`, `KernelResources` |
| Describe a question and inspect answers | `api.fact`, `FactQuery`, `FactReport` |
| Run or combine requests | `KernelExtractors` |
| Read selected input incrementally | `KernelScan` |
| Supply a provider | `api.provider` |

Providers interpret bytes and supply evidence. Report assembly groups candidates
and records disagreements. Applications decide whether to use and store a
result. Keep format parsing in the relevant provider and share container
handling through resource preparation.

## Source tree in this snapshot

Both `:android` and `:jvm` depend on `:engine`. The main JAR contains the
public Java types and Kotlin implementation. Keep platform loading and
packaging in the respective wrappers. Both wrappers use native sources
under `decoder-shared/`, which is a source directory, not a Gradle project.
The JVM wrapper is needed for the experimental desktop decoder only.
See [platform build requirements](../../CONTRIBUTING.md#platform-builds-in-this-checkout).

Direct extraction manages temporary resources. Callers who explicitly prepare
resources own their lifetime. [Examples](../guides/prepared-resources.md) show
where to close them.

## Where should a change go?

| Change | Owner | Dependency direction |
|---|---|---|
| Query, value or result contract | Main JAR, `api.fact` | Keep platform types out of public signatures. |
| Source declaration and resource lifetime | Main JAR, `api.resource` | Share preparation across providers. |
| Format interpretation | Engine provider for that format | Consume prepared views and return evidence. |
| Platform loading and packaging | Android or JVM wrapper | Wrappers depend on the engine. The engine must build without either wrapper. |

## API compatibility

For 0.x snapshots, use documented public entry points and recompile when
upgrading. Treat packages containing `internal` as implementation details
even when Java visibility permits access. This preview makes no binary
compatibility guarantee across versions.
