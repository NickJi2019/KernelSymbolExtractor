# Build and test KSE

**English** · [简体中文](CONTRIBUTING_ZH.md)

Use the Gradle wrapper with JDK 21. `:engine` provides the Java API, Kotlin DSL and Java SLEIGH runtime; `:android` depends on engine; `:cli` is a standalone application without Maven coordinates. Library and CLI runtimes require Java 17; Android requires API 31 or later.

## Prepare the build environment

The necessary Java SLEIGH sources are checked in under `engine/src/sleigh/java` and compile directly with `--release 17`. The original validated SLA is a fixed resource. No Ghidra checkout, distribution download, JDK 25, C++ compiler, R8 trimming or Shadow relocation is required for the engine. Use JDK 21 for Gradle and JDK 17 for compatibility tests. Android tasks require SDK `platforms;android-37.0`, build-tools 37.0.0 and `ANDROID_HOME`.

[Source provenance](engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md) records the upstream revision, modifications and SLA identity. Outputs default to each module’s `build/` directory.

## Build and test

Choose tasks for the changed area; every edit does not require the entire suite.

| Change | Standard entry point |
|---|---|
| Engine implementation or API | `./gradlew :engine:test` |
| Code rules or SLEIGH execution | `./gradlew :engine:sleighTest` |
| Packaged Java backend | `./gradlew :engine:packagedSleighTest` |
| Public Java documentation | `./gradlew :engine:javadoc` |
| Android facade and packaging | `./gradlew :android:testDebugUnitTest :android:assembleRelease` |
| CLI and distribution | `./gradlew :cli:check :cli:installDist` |
| Android shell CLI | `./gradlew :cli-android:installDist` or `:cli-android:distZip` |

Ordinary builds do not start emulators, run additional GPG verification, or launch consumer builds. The former JNI oracle build is retired; historical differential results remain in the master plan.

## Local Maven artifacts and independent consumers

`maven-publish` writes both modules directly to `build/consumer-repository`, without custom copying, manifests or digest wrappers:

```sh
./gradlew publishAllPublicationsToConsumerRepository
version="$(sed -n 's/^VERSION_NAME=//p' gradle.properties)"
repo="$PWD/build/consumer-repository"
./gradlew -p samples/java-consumer -PkseVersion="$version" -PstagedRepository="$repo" test
./gradlew -p samples/android-consumer -PkseVersion="$version" -PstagedRepository="$repo" assembleRelease assembleReleaseAndroidTest
```

These independent projects resolve the fixed KSE version exclusively from the explicit directory. Other dependencies use their declared repositories; KSE is not replaced with a project or composite build. Java tests exercise the public API; the Android build produces release/R8 APKs. Prepare a device and run `connectedReleaseAndroidTest` with the same version and repository arguments to execute instrumentation. Building an APK does not establish a device test pass.

To install into your personal Maven repository, use `:engine:publishToMavenLocal :android:publishToMavenLocal`. Local operations do not upload remotely; production consumers use published fixed versions.

## Examples and documentation

First Symbol examples continue to use a published version, separately from the current-source consumers above. The Java example uses an invented System.map; Android reads the same input from an asset.

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

The [async example](docs/guides/async-extraction.md#process-several-sources-together) uses the current
checkout without local publication. To verify [Android progress](docs/tutorials/android.md#show-progress-in-the-ui),
run the following on your selected API 31 or newer test device.

```sh
./gradlew :android:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=example.LookupUiTest
```

- [Java tutorial](docs/tutorials/first-symbol.md) and [Android tutorial](docs/tutorials/android.md).
- [Rule authoring](docs/guides/code-rules.md), [CLI and output selection](docs/guides/cli.md), and [resource ownership](docs/guides/prepared-resources.md).
- [Module boundaries](docs/development/module-boundaries.md) and [publishing](docs/development/publishing.md).
- [Current plan](docs/plan/MASTER-PLAN.md), [history](docs/plan/history.md), [engineering standards](docs/development/engineering-standards.md), and [documentation standards](docs/development/documentation-standards.md).

Keep formatting, file moves and behavioral changes separate. Update the owning guide when public entry points, supported boundaries or build commands change.
