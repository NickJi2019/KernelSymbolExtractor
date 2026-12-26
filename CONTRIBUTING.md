# Build and test KSE

**English** · [简体中文](CONTRIBUTING_ZH.md)

Use the Gradle wrapper with JDK 21. The engine targets Java 17 and can
be published locally without an Android SDK. For Android tasks, set
`ANDROID_HOME` to an SDK with platform 37. The [sample app](docs/tutorials/android.md#android-compatibility)
sets its minimum to API 31.

The repository contains `:engine` and `:android`. The engine hosts the Java API
and Kotlin/JVM implementation. The Android module depends on the engine.

## Local Maven artifacts

For a Java consumer, install the engine artifact in the local Maven repository:

```sh
./gradlew :engine:publishToMavenLocal
```

For an Android consumer, install both modules:

```sh
./gradlew :engine:publishToMavenLocal :android:publishToMavenLocal
```

Consumer builds can resolve these local artifacts with `mavenLocal()` in their
dependency repositories. This installs artifacts on the current machine and
does not publish them remotely.

## Maintainer documentation

- [Publish to Maven Central and GitHub Packages](docs/development/publishing.md): credentials, workflow and availability checks.
- [Module boundaries](docs/development/module-boundaries.md): where code belongs and allowed dependencies.
- [Current plan](docs/plan/MASTER-PLAN.md) and [historical work](docs/plan/history.md).
- [Engineering standards](docs/development/engineering-standards.md) and
  [documentation organization](docs/development/documentation-standards.md).

## Examples

The [Java sample](samples/first-symbol/java) uses an invented System.map file
and prints `0x1020`. The [Android sample](samples/first-symbol/android) reads
the same data from an app asset. Both share their lookup code in
`samples/first-symbol/common/example/`.

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

The guides explain [Java lookup](docs/tutorials/first-symbol.md),
[Android integration](docs/tutorials/android.md), and
[prepared resource ownership](docs/guides/prepared-resources.md).

## Verify a change

Run the relevant checks from the repository root. The tutorials use published
artifacts. To check local library changes, use the [isolated consumers](#verify-artifact-resolution).

| Change                       | Check                                                               |
|------------------------------|---------------------------------------------------------------------|
| Engine implementation or API | `./gradlew :engine:test`                                            |
| Public Java documentation    | `./gradlew :engine:javadoc`                                         |
| Android facade               | `./gradlew :android:assembleRelease`                                |
| Java tutorial                | `./gradlew -q -p samples/first-symbol/java run`                     |
| Android tutorial             | `./gradlew -p samples/first-symbol/android lintDebug assembleDebug` |

Both builds compile [Examples.java](samples/first-symbol/common/example/Examples.java)
and [ImageQueries.java](samples/first-symbol/common/example/ImageQueries.java).
The JVM launcher reads the same [sample inputs](samples/first-symbol/shared)
that are packaged as Android assets.
Run `./gradlew -q -p samples/first-symbol/java run --args=all` to exercise
[all five capabilities](docs/tutorials/extraction.md) on synthetic inputs.
For device checks, follow the [Android tutorial](docs/tutorials/android.md#run-the-bundled-app).

## Verify artifact resolution

The First Symbol projects resolve KSE from Maven Central. The separate
`samples/java-consumer` and `samples/android-consumer` projects require an
explicit Maven repository directory and version. After installing both
artifacts locally, run these checks with your actual repository path.

```sh
repo="$HOME/.m2/repository"
./gradlew -p samples/java-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 verifyResolvedKseArtifacts
./gradlew -p samples/android-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 verifyResolvedKseArtifacts
```

These tasks check which KSE modules and versions Gradle resolved. They
do not compile the consumer sources or run the smoke tests. To exercise
the consumers against the same repository, run the following commands.

```sh
./gradlew -p samples/java-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 check
./gradlew -p samples/android-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 test lintDebug assembleDebug
```

The Java test runs the same checks as `verifyExternalProviderAnalyzerContract`.
The Android tests run on the host JVM. Building the APK does not exercise it on a device.

Keep file moves separate from behavior changes. Update the relevant guide when
a public entry point or supported input changes. Check the version and
artifact a consumer actually resolves when changing publication metadata.
