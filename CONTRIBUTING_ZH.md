# 构建和测试 KSE

[English](CONTRIBUTING.md) · **简体中文**

使用 Gradle Wrapper 和 JDK 21。`:engine` 提供 Java API、Kotlin DSL 和 Java SLEIGH 运行时；`:android` 依赖 engine；`:cli` 是独立命令行应用，不发布 Maven 坐标。库和 CLI 的运行要求为 Java 17，Android 最低 API 31。

## 准备构建环境

必要的 Java SLEIGH 源码已纳入 `engine/src/sleigh/java`，直接按 `--release 17` 编译；原已验证 SLA 作为固定资源保存。engine 不再需要 Ghidra checkout、发行包下载、JDK 25、C++ 编译器、R8 裁剪或 Shadow 重定位。Gradle 使用 JDK 21，兼容测试使用 JDK 17。Android 任务需要 SDK `platforms;android-37.0`、build-tools 37.0.0 和 `ANDROID_HOME`。

[源码来源说明](engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md)记录上游 revision、修改和 SLA 身份。构建输出默认在各模块的 `build/`。

## 构建与测试

按改动面选择任务，不必每次运行全部测试。

| 变更 | 标准入口 |
|---|---|
| Engine 实现或 API | `./gradlew :engine:test` |
| Code 规则或 SLEIGH 执行 | `./gradlew :engine:sleighTest` |
| 打包后的 Java 后端 | `./gradlew :engine:packagedSleighTest` |
| 公共 Java 文档 | `./gradlew :engine:javadoc` |
| Android 封装与打包 | `./gradlew :android:testDebugUnitTest :android:assembleRelease` |
| CLI 与分发 | `./gradlew :cli:check :cli:installDist` |
| Android shell CLI | `./gradlew :cli-android:installDist` 或 `:cli-android:distZip` |

普通构建不启动模拟器，不运行额外 GPG 验签或 consumer 子构建。原 JNI 对照构建入口已退役，历史差分结果保留在唯一计划中。

## 本地 Maven 与独立 consumer

`maven-publish` 直接把两个模块发布到仓库内的 `build/consumer-repository`，没有自定义复制、manifest 或摘要包装：

```sh
./gradlew publishAllPublicationsToConsumerRepository
version="$(sed -n 's/^VERSION_NAME=//p' gradle.properties)"
repo="$PWD/build/consumer-repository"
./gradlew -p samples/java-consumer -PkseVersion="$version" -PstagedRepository="$repo" test
./gradlew -p samples/android-consumer -PkseVersion="$version" -PstagedRepository="$repo" assembleRelease assembleReleaseAndroidTest
```

两个独立项目只从显式目录解析固定 KSE 版本；其余依赖使用各自声明的仓库，不使用 `project` 或 `includeBuild` 替换。Java 测试覆盖公开调用；Android 构建产生 release/R8 APK。设备由维护者准备，使用相同版本和仓库参数运行 `connectedReleaseAndroidTest` 才执行设备测试，构建 APK 不代表设备测试通过。

需要安装到个人 Maven 本地仓库时使用 `:engine:publishToMavenLocal :android:publishToMavenLocal`。这些本地操作不上传远端；production consumer 使用已发布的固定版本。

## 示例与文档

First Symbol 示例继续使用已发布版本；它们与上述当前源码 consumer 分开。Java 示例使用虚构 System.map，Android 示例从 asset 读取相同输入。

```sh
./gradlew -q -p samples/first-symbol/java run
./gradlew -p samples/first-symbol/android assembleDebug
```

[异步示例](docs/guides/async-extraction_ZH.md#同时处理多个来源)直接使用当前源码，无需发布到本地仓库。
验证 [Android 进度显示](docs/tutorials/android_ZH.md#在界面中显示进度)时，在选定的 API 31 或更高版本测试设备上执行以下命令。

```sh
./gradlew :android:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=example.LookupUiTest
```

- [Java 入门](docs/tutorials/first-symbol_ZH.md)与[Android 入门](docs/tutorials/android_ZH.md)。
- [规则编写](docs/guides/code-rules_ZH.md)、[CLI 与输出选择](docs/guides/cli_ZH.md)、[资源所有权](docs/guides/prepared-resources_ZH.md)。
- [模块边界](docs/development/module-boundaries_ZH.md)与[发布流程](docs/development/publishing_ZH.md)。
- [当前计划](docs/plan/MASTER-PLAN.md)、[历史索引](docs/plan/history.md)、[工程规范](docs/development/engineering-standards.md)及[文档规范](docs/development/documentation-standards.md)。

将排版、文件移动和行为变化分开。公共入口、支持边界或构建命令变化时，同步其所属指南。
