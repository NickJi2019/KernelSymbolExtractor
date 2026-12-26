# KSE 首版计划

首版向 Java 和 Android 调用者提供内核元数据查询。范围见
[发布说明](../release-notes/0.1.0.md)，输入条件见
[格式参考](../reference/inputs.md)。

## 0.1.0 发布与示例验证

两个制品已可从 Maven Central 下载。用户要求安装和示例直接使用已发布版本。
按首次阅读审查意见，补齐五类能力的[输入、调用和结果](../tutorials/extraction.md)，
保留贡献者单独验证本地制品的路径。JVM 示例使用合成文件，Android 示例验证构建和 lint。
第二轮初读复审后，按用户要求把示例文件和查询逻辑移到 JVM 与 Android 的共享目录。
示例区分查询未命中、输入不可用和文件打开失败。独立 Java 工程用公开制品验证首页、
入门和完整调用，Android 构建与 lint 覆盖共享示例源码。
这些检查不覆盖真机运行或特定内核，发布记录见[版本说明](../release-notes/0.1.0.md)。

本计划仅跟踪元数据查询首版；其它研究不属于本次发布范围。

[历史索引](history.md) 保留拆分前的计划、旧接口说明和审计数据入口。

## 文档入口整理（2026-12-26）

按用户要求参考 SQLAlchemy 的统一教程与任务导航，整理现有首版文档。
README 负责项目入口；docs/README 负责调用者阅读路径；CONTRIBUTING 负责维护者入口。
安装与发布操作分别集中，模块边界归维护者文档，API 索引指向现有源码和 Javadoc。
未改变公共 API、制品或发布状态，未将未来／历史研究混入当前使用指南。

```mermaid
flowchart TD
    Readme[README] --> Docs[调用者文档首页]
    Docs --> Learn[安装与第一次调用]
    Docs --> Tasks[按任务查指南]
    Docs --> Reference[API 与格式参考]
    Readme --> Contribute[CONTRIBUTING]
    Contribute --> Development[构建、模块与发布]
    Contribute --> Plan[当前计划与历史]
```

## Maven Central、GitHub Packages 与 GitHub Release

按用户要求，在 [Publish to Maven Central and GitHub Packages](../../.github/workflows/publish-maven-central.yml) 中使用两个 job。保留两个模块的 Maven 坐标、签名、Central 上传任务及 Release 附件来源。

- 新增 GitHub Packages 发布目标。按 [GitHub Gradle registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry) 和 [Gradle Maven Publish](https://docs.gradle.org/current/userguide/publishing_maven.html)，根 `build.gradle.kts` 统一注册本仓库的 Maven 发布地址，复用 engine 和 android 的签名 publication。只为 `publish` 增加 `packages: write`，Gradle 以运行人和内置令牌认证，不新增 Secret。消费示例仍使用 Central。
- 同一次 Gradle 调用执行 Central 和 GitHub Packages 两个目标。两处均成功后才进入 Release。仓库间无原子提交，部分失败时只补缺失的仓库和模块，不重发已发布版本。更新中英文发布说明；本地核对任务图、离线聚合、模拟 Maven 端点的两个模块和 CI 语法，不向远端发布或补发 0.1.0。
- `publish` 用 job 条件限定 `main` 或标签。读取 `VERSION_NAME` 后仅检查标签是否匹配，删除版本正则与 Secrets 预检。签名和认证交给 Gradle 与 Central。
- 按 [nmcp 1.6.2 的模块仓库布局](https://github.com/GradleUp/nmcp/blob/v1.6.2/nmcp/src/main/kotlin/nmcp/internal/DefaultNmcpExtension.kt#L17) 从各模块 `build/nmcp/m2` 直接选择当前版本主 JAR、AAR，省去复制和改名。[upload-artifact 保留公共根以下的目录](https://github.com/actions/upload-artifact#upload-using-a-wildcard-pattern)，softprops 递归匹配两个确切文件名。升级插件时用 `nmcpZipAggregation` 核对路径和聚合包内容。
- 按 GitHub Actions 的[同次运行制品传递](https://docs.github.com/en/actions/how-tos/writing-workflows/choosing-what-your-workflow-does/storing-and-sharing-data-from-a-workflow)和[单独重跑 job](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs)机制，`publish` 输出版本号、保存 JAR 和 AAR，`release` 通过 `needs` 取得版本和成功状态，下载本次制品。取消跨工作流触发、运行编号输入和运行身份查询。
- 仅 `release` 获得仓库内容写权限。按用户要求采用 [softprops/action-gh-release v3.1.1](https://github.com/softprops/action-gh-release/blob/v3.1.1/action.yml)，固定提交。由 Action 创建缺失标签、生成变更说明并上传本次构建的两个指定文件。正文保留 Maven 坐标、中英文文档和运行链接，取消手写摘要。缺文件失败，同名附件不覆盖。无需等待 Central 同步。
- 按用户要求删除标签和 Release 预检及跳过条件。`release` 只下载制品并调用 softprops。[已有标签的目标提交由 GitHub 保持不变](https://docs.github.com/en/rest/releases/releases#create-a-release)。Action 可复用草稿、更新正文并补齐缺失附件。GitHub 发布失败时只重跑 `release`。本地验证不上传，完整链路待下次正式发布验证。

```mermaid
flowchart TD
    Publish[publish · 同一次 Gradle 构建] --> Central[Maven Central]
    Publish --> Packages[GitHub Packages]
    Central --> Artifacts[输出版本并直接保存 nmcp 主 JAR 和 AAR]
    Packages --> Artifacts
    Artifacts --> Release[release · 下载本次制品]
    Release --> Attach[softprops · 发布说明和两个附件]
```

0.1.0 的运行没有保存制品。一次性补发只允许已核实的运行 `51882538745`、提交 `46de83f2b3cc0cddb9737cc138fa42de0d06f13d`、版本 `0.1.0` 和已记录的两个 Central 文件摘要，已通过[独立补发任务](https://github.com/NickJi2019/KernelSymbolExtractor/actions/runs/51887970989)创建 [v0.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v0.1.0)。公开下载的两个附件均与版本说明中的 SHA-256 一致，补发特例已删除。补标触发的旧上传任务已在 SDK 准备阶段取消，未执行 Maven 上传。
