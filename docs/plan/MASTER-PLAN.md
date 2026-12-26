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

## GitHub Release 与补发

用户要求 Maven 发布后自动创建 GitHub Release，并补齐 0.1.0。按最新要求，后续附件改用同次 Actions 构建的主 JAR 和 AAR。保留 Maven 的触发方式、坐标、签名、Gradle 任务和权限。

- `publish-maven-central.yml` 在 nmcp 成功后保存版本和同次构建的两个文件。`github-release.yml` 接收成功运行结束事件，手动恢复时只接受运行编号。它校验本仓库的工作流路径、成功状态和提交，读取该运行的制品，不检出或执行其中的代码。
- 只给 GitHub Release 工作流写入内容和读取 Actions 的权限，不使用发布凭据。确认 Central 两个制品和 POM 已公开后，用内置令牌发布，避免标签再触发 Maven。标签冲突停止，已完成的 Release 保留，草稿或不完整附件报错。
- 0.1.0 的运行没有保存制品。一次性补发只允许已核实的运行 `51882538745`、提交 `46de83f2b3cc0cddb9737cc138fa42de0d06f13d`、版本 `0.1.0` 和已记录的两个 Central 文件摘要，已通过[独立补发任务](https://github.com/NickJi2019/KernelSymbolExtractor/actions/runs/51887970989)创建 [v0.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v0.1.0)。公开下载的两个附件均与版本说明中的 SHA-256 一致，补发特例已删除。
- 对照 GitHub Actions 的事件触发规则和 gh release create 的 --verify-tag 语义。双语发布指南记录流程。验证语法、版本和标签冲突、未就绪、重复运行及附件摘要。后续仅重试 GitHub 步骤，不重发同版本 Maven。补标触发的旧上传任务已在 SDK 准备阶段取消，未执行 Maven 上传。新版本从 Actions 制品自动取件的完整链路待下次正式发布验证。

```mermaid
flowchart TD
    Publish[Maven 发布任务] --> Artifacts[保存同次构建的版本与 JAR、AAR]
    Artifacts --> Run[核对成功运行和提交]
    Retry[手动指定运行编号] --> Run
    Run --> Central[检查 Central 可用性]
    Central --> Tag[核对版本标签与已有 Release]
    Tag --> Release[发布 GitHub Release 和附件]
```
