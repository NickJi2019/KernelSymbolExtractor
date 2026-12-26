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

## API compatibility

For `0.x` versions, use documented public entry points and recompile when
upgrading. Treat packages containing `internal` as implementation details even
when Java visibility permits access. Binary compatibility across `0.x`
versions is not guaranteed.
