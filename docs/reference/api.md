# API entry points

**English** · [简体中文](api_ZH.md)

[Documentation home](../README.md) · [Runnable examples](../tutorials/extraction.md)

Start with [one symbol lookup](../tutorials/first-symbol.md). Use this
index to find the class responsible for each step.

| Responsibility | Public entry point | Usage guide |
|---|---|---|
| Extract facts with preparation managed by the library | `KernelExtractors` | [First lookup](../tutorials/first-symbol.md) |
| Start, track and cancel extraction (since 1.1.0) | `KernelExtractors.extractAsync`, `KernelExtractor.extractAsync`, `ExtractionTask`, `ExtractionProgress` | [Show progress](../guides/async-extraction.md) |
| Declare input kind and supply stable bytes | `KernelSource`, JDK `Path` / `ByteBuffer` | [Inputs](inputs.md) |
| Configure an extractor with a rule set | `KernelExtractors.withCodeRules`, `KernelExtractor` | [Use Code](../guides/code-provider.md) |
| Declare rules and match targets | `CodeRules`, `CodeTarget`, `FactQuery.matchesCodeTarget` | [Java factories and Kotlin DSL](../guides/code-rules.md) |
| Rule values, conditions, captures and memory premises | `CodeExpression`, `CodeCondition`, `CodeCapture`, `CodeMemorySpan`, `CodeMemoryAccess`, `CodePrivateRegion` | [Rule contract (1.1.0)](code-rules.md) |
| Ask typed questions and inspect candidates | `FactQuery`, `FactReport` | [Reading results](../guides/reading-results.md) |
| Trace rule attempts and candidate evidence | `CodeRuleObservation`, `CodeSemanticProof`, `CodeWitnessSelection` | [Read the report](../guides/code-provider.md#read) |
| Inspect results or opt into output selection | `FactReport.result`, `FactReport.output`, `FactOutput` | [Output selection and CLI](../guides/cli.md) |
| Enumerate resources or reuse a selected view | `KernelResources.prepare` (deprecated since 1.1.0, still supported) | [Preparation](../guides/prepared-resources.md) |
| Scan symbols, BTF observations or a selected tree | `KernelExtractors.scanSymbols`, `scan`, `scanDeviceTree` | [Streaming examples](../tutorials/extraction.md#streaming-scans) |
| Analyze prepared inputs or scan trees on Android | `AndroidKernelExtractors.analyzer`, `scanDeviceTree` | [Android tutorial](../tutorials/android.md#which-api-should-i-call) |
| Implement a provider | `KernelEvidenceProvider` | [Module responsibilities](../development/module-boundaries.md) |

## Read the API documentation

Download the 1.1.0 Javadoc for the
[engine](https://repo.maven.apache.org/maven2/io/github/nickji2019/kernel-symbol-extractor/1.1.0/kernel-symbol-extractor-1.1.0-javadoc.jar)
or [Android facade](https://repo.maven.apache.org/maven2/io/github/nickji2019/kernel-symbol-extractor-android/1.1.0/kernel-symbol-extractor-android-1.1.0-javadoc.jar).
Attach the archive in your IDE or extract it and open `index.html`.
Use the version matching your dependency.

You can also generate Javadoc from the matching source version.

```sh
./gradlew :engine:javadoc :android:javaDocReleaseJar
```

The engine HTML starts at `engine/build/docs/javadoc/index.html`. Android's
Javadoc JAR is generated under `android/build/`.
See [contributor prerequisites](../../CONTRIBUTING.md) before building.

Until generated documentation is attached, the current source provides the
exact signatures and contracts:

- [KernelExtractors](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelExtractors.java)
- [KernelExtractor](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelExtractor.java)
- [ExtractionState](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionState.java)
- [ExtractionStage](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionStage.java)
- [SourceProgress](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/SourceProgress.java)
- [SourceExecutionState](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/SourceExecutionState.java)
- [ExtractionTask](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionTask.java)
- [ExtractionProgress](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionProgress.java)
- [ExtractionOptions](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/execution/ExtractionOptions.java)
- [KernelResources](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelResources.java)
- [KernelScan](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/KernelScan.java)
- [FactQuery](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/fact/FactQuery.java)
- [FactReport](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/fact/FactReport.java)
- [KernelSource](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/resource/KernelSource.java)
- [KernelEvidenceProvider](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/provider/KernelEvidenceProvider.java)
- [AndroidKernelExtractors](../../android/src/main/java/io/github/nickji2019/kernelsymbolextractor/android/AndroidKernelExtractors.java)

Packages containing `internal` are implementation details, even when their
classes are visible to Java. See [API compatibility](../development/module-boundaries.md#api-compatibility).
