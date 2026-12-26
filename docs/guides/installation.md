# Install KSE from Maven Central

**English** · [简体中文](installation_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Use one of the two published dependencies. The Android facade brings in
the engine and its Java APIs. Both artifacts depend on the Kotlin standard
library, which Gradle and Maven resolve automatically.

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
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
```

For Maven, add this entry under `<dependencies>` in `pom.xml`. Central is
already a default repository.

```xml
<dependency>
  <groupId>io.github.nickji2019</groupId>
  <artifactId>kernel-symbol-extractor</artifactId>
  <version>0.1.0</version>
</dependency>
```

Continue with [a first symbol lookup](../tutorials/first-symbol.md) or
[the five extraction examples](../tutorials/extraction.md).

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
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:0.1.0")
}
```

The [Android example](../tutorials/android.md#android-compatibility) uses Java 17,
`compileSdk = 37` and `minSdk = 31`. The AAR requires compile SDK 37 or later.
ARM64 describes a supported input image. Neither artifact requires an ARM64 host.

## Run the repository samples

The repository wrapper uses JDK 21. For Android, also install SDK Platform 37
and set `ANDROID_HOME`. The [Java sample](../../samples/first-symbol/java)
and [Android sample](../../samples/first-symbol/android) resolve version
`0.1.0` directly from Central. You can run them without building KSE locally.
