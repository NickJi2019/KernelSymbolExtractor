# Build and test KSE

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

## Maven Central publishing

The `Publish Maven Central` GitHub Actions workflow can be run manually from
`main` or by pushing a `v<version>` tag that matches `VERSION_NAME` in
`gradle.properties`. GradleUp nmcp aggregates the signed engine and Android
publications into one Central Portal deployment and waits for publication.

Configure these repository Actions secrets before running the workflow:

- `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`: a Central Portal user
  token's username and password.
- `SIGNING_KEY`: the ASCII-armored OpenPGP private key.
- `SIGNING_PASSWORD`: the private key's passphrase, if it has one. Leave this
  secret unset for a key with an empty passphrase.

Publish the matching public key to a key server supported by Central before
the first deployment, such as `keyserver.ubuntu.com`, `keys.openpgp.org`, or
`pgp.mit.edu`.

Normal local builds and `publishToMavenLocal` do not require signing
credentials. CI sets `releaseSigning=true`, so the workflow fails if signing
cannot be completed. The equivalent local Portal task is
`./gradlew -PreleaseSigning=true publishAggregationToCentralPortal`, with the
Central Portal credentials, signing key, and optional passphrase supplied
through a protected Gradle environment.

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

Run the relevant checks from the repository root. Reinstall any changed
artifacts before running the standalone examples.

| Change                       | Check                                                               |
|------------------------------|---------------------------------------------------------------------|
| Engine implementation or API | `./gradlew :engine:test`                                            |
| Public Java documentation    | `./gradlew :engine:javadoc`                                         |
| Android facade               | `./gradlew :android:assembleRelease`                                |
| Java tutorial                | `./gradlew -q -p samples/first-symbol/java run`                     |
| Android tutorial             | `./gradlew -p samples/first-symbol/android lintDebug assembleDebug` |

Both example builds compile [ImageQueries.java](samples/first-symbol/common/example/ImageQueries.java).
The launchers run only First Symbol. Use a matching input to exercise the
Image queries. For device checks, follow the [Android tutorial](docs/tutorials/android.md#run-the-bundled-app).

## Verify artifact resolution

The First Symbol projects use `mavenLocal()`. The separate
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
