# Install KSE

**English** · [简体中文](installation_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Looking for the command line? [Download the standalone CLI](cli.md). The dependencies below are for applications.

Use one of the two published dependencies. The Android facade brings in
the engine and its Java APIs. Both artifacts depend on the Kotlin standard
library, which Gradle and Maven resolve automatically.

Maven Central requires no credentials. To use GitHub instead, follow the
[GitHub Packages instructions](#github-packages).

After installation, follow [first call](../tutorials/first-symbol.md) → [result handling](reading-results.md) → [input release](../reference/inputs.md#when-can-i-change-or-release-inputs).

## JVM

Use Java 17 or later. For Gradle, enable Maven Central in `settings.gradle.kts`.

```kotlin
dependencyResolutionManagement {
    repositories { mavenCentral() }
}
```

Add the engine to the application's `build.gradle.kts`.

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
```

For Maven, add this entry under `<dependencies>` in `pom.xml`. Central is
already a default repository.

```xml
<dependency>
  <groupId>io.github.nickji2019</groupId>
  <artifactId>kernel-symbol-extractor</artifactId>
  <version>1.1.0</version>
</dependency>
```

Continue with [a first symbol lookup](../tutorials/first-symbol.md) or
[examples for all six providers](../tutorials/extraction.md).

## Android

Keep Google's repository for Android dependencies and Maven Central for KSE.
In `settings.gradle.kts`, use the existing repositories block if present.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

In the app's `build.gradle.kts`, use the Android dependency alone.

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:1.1.0")
}
```

The [Android example](../tutorials/android.md#android-compatibility) uses Java 17,
`compileSdk = 37` and `minSdk = 31`. The AAR requires compile SDK 37 or later.
ARM64 describes a supported input image. Neither artifact requires an ARM64 host.

## GitHub Packages

The [JVM package](https://github.com/NickJi2019/KernelSymbolExtractor/packages/3493227)
and [Android package](https://github.com/NickJi2019/KernelSymbolExtractor/packages/3493229)
use the same coordinates as Maven Central. Keep the dependency from the
[JVM](#jvm) or [Android](#android) section and change the repository settings.

### Authentication

GitHub requires authentication even for these public packages. Set two
environment variables in the shell or IDE that runs your build.

- `GPR_USER` — your GitHub username.
- `GPR_TOKEN` — a [personal access token (classic)](https://docs.github.com/en/packages/learn-github-packages/about-permissions-for-github-packages) with `read:packages`.

Keep the token out of project files. In GitHub Actions, a workflow with access
to the package can use `github.actor` and `github.token` for these variables
with `packages: read`.

### Gradle Kotlin DSL

In `settings.gradle.kts`, merge this into your existing repository configuration.
`exclusiveContent` routes only the two KSE modules to GitHub Packages. Keep
Central for Kotlin and other dependencies. JVM-only projects can omit `google()`.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository {
                maven {
                    url = uri("https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor")
                    credentials {
                        username = providers.environmentVariable("GPR_USER").get()
                        password = providers.environmentVariable("GPR_TOKEN").get()
                    }
                }
            }
            filter {
                includeModule("io.github.nickji2019", "kernel-symbol-extractor")
                includeModule("io.github.nickji2019", "kernel-symbol-extractor-android")
            }
        }
    }
}
```

### Apache Maven

Add the server to `~/.m2/settings.xml`. If the file already exists, merge the
`<server>` entry into `<servers>`.

```xml
<settings>
  <servers>
    <server>
      <id>github-kse</id>
      <username>${env.GPR_USER}</username>
      <password>${env.GPR_TOKEN}</password>
    </server>
  </servers>
</settings>
```

Add the repository under `<project>` in `pom.xml` alongside the [JVM dependency](#jvm).
The repository and server IDs must match.

```xml
<repositories>
  <repository>
    <id>github-kse</id>
    <url>https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor</url>
  </repository>
</repositories>
```

If the build returns `401`, check that the build process sees both variables
and that the token has `read:packages`. To install without credentials, use
Maven Central alone.

## Run the repository samples

The repository wrapper uses JDK 21. For Android, also install SDK Platform 37
and set `ANDROID_HOME`. The [Java sample](../../samples/first-symbol/java)
and [Android sample](../../samples/first-symbol/android) resolve version
`1.1.0` directly from Central. You can run them without building KSE locally.
