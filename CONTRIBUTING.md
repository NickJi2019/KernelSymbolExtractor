# Build and test KSE

Use the Gradle wrapper with JDK 21. The engine targets Java 17. Android tasks
also require an Android SDK with platform 37; the Android library supports API
31 and later.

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

Keep file moves separate from behavior changes. Update the relevant guide when
a public entry point or supported input changes. Check the version and
artifact a consumer actually resolves when changing publication metadata.
