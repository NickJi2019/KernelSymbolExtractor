# 发布到 Maven Central 和 GitHub Packages

[English](publishing.md) · **简体中文**

`Publish to Maven Central and GitHub Packages` GitHub Actions 工作流可从 `main` 手动运行，也可通过推送与 `gradle.properties` 中 `VERSION_NAME` 匹配的 `v<version>` 标签来触发。GradleUp nmcp 会将已签名的核心库和 Android 发布内容汇总为一次 Central Portal 部署，并提交以自动发布。`publish` 任务成功结束时状态可能为 `PUBLISHING`。请在 Portal 中确认状态为 `PUBLISHED`，并在宣布可用前检查公开下载。

运行工作流前，请配置以下仓库 Actions secrets：

- `MAVEN_CENTRAL_USERNAME` 和 `MAVEN_CENTRAL_PASSWORD`：Central Portal 用户令牌的用户名和密码。
- `SIGNING_KEY`：ASCII 装甲格式的 OpenPGP 私钥。
- `SIGNING_PASSWORD`：私钥的口令（如果有）。对于口令为空的密钥，请不要设置此 secret。

首次部署前，请将匹配的公钥发布到 Central 支持的密钥服务器，包括 `keyserver.ubuntu.com` 和 `keys.openpgp.org`。此前0.1.0发布记录中，仅上传到 Ubuntu 不足以通过 Portal 验证。

常规本地构建和 `publishToMavenLocal` 不需要签名凭据。CI 会设置 `releaseSigning=true`，因此如果无法完成签名，工作流就会失败。对应的本地 Portal 任务为 `./gradlew -PreleaseSigning=true publishAggregationToCentralPortal`，Central Portal 凭据、签名密钥及可选口令需通过受保护的 Gradle 环境提供。

## 构建与签名边界

维护者环境和本地consumer命令统一见[构建指南](../../CONTRIBUTING_ZH.md)。发布 workflow 构建两个 CLI ZIP，并由 Gradle signing 生成库签名、maven-publish／nmcp 构建并上传两个库；不运行测试、check、独立 consumer 或本地测试仓库发布。普通 main 推送和 PR 不触发构建；仅手动执行或 v* 标签触发发布流程。签名密钥缺失或签名失败仍会使`releaseSigning=true`的发布失败。

默认使用受保护环境注入的内存密钥；已有本地GnuPG配置可显式设置`-Pkse.signingBackend=gpg`。签名身份仍由项目规定的指纹约束，不能因删除额外检查而替换密钥。`publishAllPublicationsToConsumerRepository`只写本地测试仓库，不上传；它与远端发布是不同操作。

1.1.0 当前实际状态见[唯一计划](../plan/MASTER-PLAN.md)。本页说明操作方式，不表示远端CI、签名或上传已经成功。

## 确认可用性

请在 [Central Portal](https://central.sonatype.com/publishing/deployments) 中检查部署。然后检查 `https://repo.maven.apache.org/maven2/io/github/nickji2019/` 下的核心 JAR、Android AAR 及其 POM。
当部署处于发布中时，不要再次上传相同版本。已发布的版本不可更改。

工作流定义于 [GitHub Actions](../../.github/workflows/publish-maven-central.yml)。
其 SDK 包名称为 `platforms;android-37.0`（不是 `platforms;android-37`）。

## GitHub Packages

两个仓库共用同一次 Gradle 构建、同一版本和签名。GitHub Packages 的 Maven 地址是
`https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor`。
只有 `publish` 任务获得 `packages: write`，使用运行人的用户名和内置 `GITHUB_TOKEN`，无需新增 Secret。
在[仓库的 Packages 页面](https://github.com/NickJi2019/KernelSymbolExtractor/packages)确认两个模块的版本。
从 GitHub Packages 安装需要[配置读取凭据](https://docs.github.com/zh/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry)，公开示例继续使用 Maven Central。

两个仓库独立接收上传。若发布中断，先核对 Central Portal 和 GitHub Packages，避免重复上传已接受的版本。
只有 GitHub Packages 缺少两个模块时，使用原发布提交、签名配置和写入凭据运行
`./gradlew -PreleaseSigning=true publishAllPublicationsToGitHubPackagesRepository`。
若只缺一个模块，给任务名加 `:engine:` 或 `:android:` 前缀。
在 Actions 外，Gradle 从 `GitHubPackagesUsername` 和 `GitHubPackagesPassword` 读取凭据，请放在用户级 Gradle 配置中。

## GitHub Release

发布流程在 `ubuntu-24.04` 上的单个 `publish` job 内顺序完成：

1. 用标准 `:cli:distZip :cli-android:distZip` 构建两个 CLI ZIP。
2. Gradle signing／nmcp／maven-publish 将两个签名库上传到 Central 和 GitHub Packages。
3. [softprops/action-gh-release](https://github.com/softprops/action-gh-release) 直接读取同一 workspace 的四个文件并附加到 `v<version>`，不做跨 job 产物上传下载。publish job 同时拥有 packages:write 和 contents:write；发布凭据仅注入 Maven 上传步骤。没有独立的自动 build workflow。

| 附件 | 用途 | Maven 发布 |
|---|---|---|
| `kernel-symbol-extractor-<version>.jar` | Java／Kotlin 库 | 是 |
| `kernel-symbol-extractor-android-<version>.aar` | Android 库 | 是，依赖同版本 engine |
| `kse-<version>.zip` | JVM CLI，Java 17+ | 否 |
| `kse-android-<version>.zip` | Android shell CLI，API 31+ | 否 |

CLI 模块没有 `maven-publish` 或 Maven publication，只作为 Release 附件分发。两个 ZIP 使用同次构建的源码和版本，不另建打包流程。本地仅构建 CLI 附件可运行 `./gradlew :cli:distZip :cli-android:distZip`；仅查看库发布包可运行 `./gradlew nmcpZipAggregation`，均不上传。CLI 用法见[指南](../guides/cli_ZH.md)。

手动从 main 发布时，工作流先在构建／上传前创建并推送固定版本标签；从版本标签执行时使用该标签。版本标签已存在时应选择该标签执行，不能从 main 重新创建。这样 Release 阶段只使用已存在的标签，避免 main 在长构建期间前进后，内置 GITHUB_TOKEN 无法为旧 workflow 提交补建标签的 403。重跑时，softprops 可以发布草稿、更新发布说明和补齐缺失的附件，已有同名附件不会被覆盖。

若 Maven 上传已成功而 Release 步骤失败，先检查两个 Maven 仓库的实际状态；在 GitHub Release 页面补齐缺失附件，不直接重跑整个发布 job，以免重复上传同版本。GitHub Release 附件可能先于 Central 开放下载。

## 故障排查

| 故障 | 检查项 |
|---|---|
| 找不到 SDK 包 | 使用上面完全一致的 SDK 包名称。 |
| 找不到公钥 | 确认可从受支持的密钥服务器检索到签名指纹。仅有私钥 Secret 不够。 |
| 签名失败 | 使用与已上传私钥匹配的口令。对于未加密保护的密钥，口令留空。 |
| CI 成功但下载返回 404 | 检查 Portal 部署状态。上传被接受与公开分发是两个独立阶段。 |
