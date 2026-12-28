# 安装 KSE

[English](installation.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

只想在命令行运行？请[下载独立 CLI](cli_ZH.md)。下面的依赖供应用集成使用。

根据目标平台选择一个依赖。Android 封装会引入核心库及其 Java API。两个制品都依赖 Kotlin 标准库，Gradle 和 Maven 会自动解析该依赖。

默认使用 Maven Central，无需登录。要通过 GitHub 下载，请参阅 [GitHub Packages](#github-packages)。

安装后按[首次调用](../tutorials/first-symbol_ZH.md) → [结果判断](reading-results_ZH.md) → [输入释放](../reference/inputs_ZH.md#何时可以修改或释放输入)完成接入。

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
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
```

对于 Maven，请将此条目添加到 `pom.xml` 的 `<dependencies>` 中。Central 已是默认仓库。

```xml
<dependency>
  <groupId>io.github.nickji2019</groupId>
  <artifactId>kernel-symbol-extractor</artifactId>
  <version>1.1.0</version>
</dependency>
```

接下来阅读[首次符号查找](../tutorials/first-symbol_ZH.md)或[六种提取能力的示例](../tutorials/extraction_ZH.md)。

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
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:1.1.0")
}
```

[Android 示例](../tutorials/android_ZH.md#android-兼容性)使用 Java 17、`compileSdk = 37` 和 `minSdk = 31`。AAR 要求编译 SDK 为 37 或更高版本。ARM64 描述的是受支持的输入镜像。两个制品都不要求主机为 ARM64。

## GitHub Packages

[核心库](https://github.com/NickJi2019/KernelSymbolExtractor/packages/3493227)和
[Android 包](https://github.com/NickJi2019/KernelSymbolExtractor/packages/3493229)
在两个仓库使用相同的 Maven 坐标。保留上方 [JVM](#jvm) 或 [Android](#android) 的依赖声明，只需修改仓库配置。

### 身份验证

从 GitHub Packages 下载公开的 Maven 包也需要身份验证。请在运行构建的终端或 IDE 中设置两个环境变量。

- `GPR_USER` 为你的 GitHub 用户名。
- `GPR_TOKEN` 为具有 `read:packages` 权限的[个人访问令牌（经典）](https://docs.github.com/zh/packages/learn-github-packages/about-permissions-for-github-packages)。

请勿将令牌写入项目文件。在 GitHub Actions 中，如果工作流有权读取该包，可授予任务 `packages: read` 权限，将 `github.actor` 和 `github.token` 分别传给这两个变量。

### Gradle Kotlin DSL

在 `settings.gradle.kts` 中将以下内容合并到现有仓库配置。`exclusiveContent` 让 Gradle 只从 GitHub Packages 获取这两个 KSE 模块。保留 Maven Central 以解析 Kotlin 等依赖。纯 JVM 项目可省略 `google()`。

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

在 `~/.m2/settings.xml` 中配置凭据。如果已有该文件，将 `<server>` 条目合并到现有的 `<servers>` 中。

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

在 `pom.xml` 的 `<project>` 下添加仓库，保留上方的 [JVM 依赖](#jvm)。仓库和凭据的 `id` 必须一致。

```xml
<repositories>
  <repository>
    <id>github-kse</id>
    <url>https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor</url>
  </repository>
</repositories>
```

如果构建返回 `401`，请确认构建进程能读取两个环境变量，且令牌具有 `read:packages` 权限。如果不想配置凭据，可直接使用 Maven Central。

## 运行仓库示例

使用 JDK 21 运行仓库自带的 Gradle Wrapper。对于 Android，还需安装 SDK Platform 37 并设置 `ANDROID_HOME`。[Java 示例](../../samples/first-symbol/java)和 [Android 示例](../../samples/first-symbol/android)会直接从 Central 解析版本 `1.1.0`。无需在本地构建 KSE 即可运行这些示例。
