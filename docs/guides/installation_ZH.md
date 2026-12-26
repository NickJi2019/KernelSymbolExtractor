# 从 Maven Central 安装 KSE

[English](installation.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

根据目标平台选择一个依赖。Android 封装会引入核心库及其 Java API。两个制品都依赖 Kotlin 标准库，Gradle 和 Maven 会自动解析该依赖。

## JVM

使用 Java 17 或更高版本。对于 Gradle，请在 `settings.gradle.kts` 中启用 Maven Central。

```kotlin
dependencyResolutionManagement {
    repositories { mavenCentral() }
}
```

将核心库依赖添加到应用的 `build.gradle.kts` 中。

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
```

对于 Maven，请将此条目添加到 `pom.xml` 的 `<dependencies>` 中。Central 已是默认仓库。

```xml
<dependency>
  <groupId>io.github.nickji2019</groupId>
  <artifactId>kernel-symbol-extractor</artifactId>
  <version>0.1.0</version>
</dependency>
```

接下来阅读[首次符号查找](../tutorials/first-symbol_ZH.md)或[五个提取示例](../tutorials/extraction_ZH.md)。

## Android

保留 Android 依赖所需的 Google 仓库，并为 KSE 添加 Maven Central。在 `settings.gradle.kts` 中，如果已有仓库代码块，请使用现有代码块。

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

在应用的 `build.gradle.kts` 中，只使用 Android 依赖。

```kotlin
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:0.1.0")
}
```

[Android 示例](../tutorials/android_ZH.md#android-兼容性)使用 Java 17、`compileSdk = 37` 和 `minSdk = 31`。AAR 要求编译 SDK 为 37 或更高版本。ARM64 描述的是受支持的输入镜像。两个制品都不要求主机为 ARM64。

## 运行仓库示例

使用 JDK 21 运行仓库自带的 Gradle Wrapper。对于 Android，还需安装 SDK Platform 37 并设置 `ANDROID_HOME`。[Java 示例](../../samples/first-symbol/java)和 [Android 示例](../../samples/first-symbol/android)会直接从 Central 解析版本 `0.1.0`。无需在本地构建 KSE 即可运行这些示例。
