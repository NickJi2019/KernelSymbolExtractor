# 构建和测试 KSE

[English](CONTRIBUTING.md) · **简体中文**

使用 Gradle Wrapper 和 JDK 21。核心库面向 Java 17，可在没有 Android SDK 的情况下
发布到本地。对于 Android 任务，请将 `ANDROID_HOME` 设置为包含 platform 37 的 SDK。[示例应用](docs/tutorials/android_ZH.md#android-兼容性)
将最低版本设为 API 31。

仓库包含 `:engine` 和 `:android` 两个模块。核心库提供 Java API
和 Kotlin/JVM 实现。Android 模块依赖核心库。

## 本地 Maven 制品

对于 Java 使用者，将核心库制品安装到本地 Maven 仓库：

```sh
./gradlew :engine:publishToMavenLocal
```

对于 Android 使用者，安装两个模块：

```sh
./gradlew :engine:publishToMavenLocal :android:publishToMavenLocal
```

调用者可以在项目的依赖仓库配置中通过 `mavenLocal()` 解析这些本地制品。这会将制品安装到当前机器，
不会将其发布到远程仓库。

## 维护者文档

- [发布到 Maven Central 和 GitHub Packages](docs/development/publishing_ZH.md)：凭据、工作流和可用性检查。
- [模块边界](docs/development/module-boundaries_ZH.md)：代码应放置的位置和允许的依赖。
- [当前计划](docs/plan/MASTER-PLAN.md)和[历史工作](docs/plan/history.md)。
- [工程标准](docs/development/engineering-standards.md)和
  [文档组织](docs/development/documentation-standards.md)。

## 示例

[Java 示例](samples/first-symbol/java)使用虚构的 System.map 文件并输出 `0x1020`。[Android 示例](samples/first-symbol/android)从应用制品中
读取相同的数据。两个示例在 `samples/first-symbol/common/example/` 中共用查询代码。

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

指南介绍了 [Java 查询](docs/tutorials/first-symbol_ZH.md)、
[Android 集成](docs/tutorials/android_ZH.md)以及
[已准备资源的所有权](docs/guides/prepared-resources_ZH.md)。

## 验证变更

在仓库根目录运行相关检查。教程使用已发布的制品。要检查本地库变更，请使用[隔离使用者](#验证制品解析)。

| 变更                         | 检查                                                                |
|------------------------------|---------------------------------------------------------------------|
| 核心库实现或 API            | `./gradlew :engine:test`                                            |
| 公共 Java 文档               | `./gradlew :engine:javadoc`                                         |
| Android 封装                 | `./gradlew :android:assembleRelease`                                |
| Java 教程                    | `./gradlew -q -p samples/first-symbol/java run`                     |
| Android 教程                 | `./gradlew -p samples/first-symbol/android lintDebug assembleDebug` |

两个构建都会编译 [Examples.java](samples/first-symbol/common/example/Examples.java)
和 [ImageQueries.java](samples/first-symbol/common/example/ImageQueries.java)。
JVM 启动器读取与打包为 Android 资源的[示例输入](samples/first-symbol/shared)相同的数据。
运行 `./gradlew -q -p samples/first-symbol/java run --args=all`，即可在合成输入上测试
[全部五项功能](docs/tutorials/extraction_ZH.md)。设备检查请参照 [Android 教程](docs/tutorials/android_ZH.md#运行附带的应用)。

## 验证制品解析

First Symbol 项目从 Maven Central 解析 KSE。独立的
`samples/java-consumer` 和 `samples/android-consumer` 项目需要显式指定 Maven 仓库目录和版本。
在本地安装两个制品后，使用实际的仓库路径运行以下检查。

```sh
repo="$HOME/.m2/repository"
./gradlew -p samples/java-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 verifyResolvedKseArtifacts
./gradlew -p samples/android-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 verifyResolvedKseArtifacts
```

这些任务检查 Gradle 解析到了哪些 KSE 模块和版本。它们不会编译使用者源码，也不会运行冒烟测试。要使用同一个仓库
对使用者进行实际测试，请运行以下命令。

```sh
./gradlew -p samples/java-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 check
./gradlew -p samples/android-consumer -PstagedRepository="$repo" -PkseVersion=0.1.0 test lintDebug assembleDebug
```

Java 测试会运行与 `verifyExternalProviderAnalyzerContract` 相同的检查。
Android 测试在主机 JVM 上运行。构建 APK 不会在设备上运行它。

将文件移动与行为变更分开处理。修改公共入口或支持的输入时，请更新相关指南。更改发布元数据时，检查使用者实际解析到的版本和
制品。
