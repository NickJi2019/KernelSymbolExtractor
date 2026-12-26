# 发布到 Maven Central 和 GitHub Packages

[English](publishing.md) · **简体中文**

`Publish to Maven Central and GitHub Packages` GitHub Actions 工作流可从 `main` 手动运行，也可通过推送与 `gradle.properties` 中 `VERSION_NAME` 匹配的 `v<version>` 标签来触发。GradleUp nmcp 会将已签名的核心库和 Android 发布内容汇总为一次 Central Portal 部署，并提交以自动发布。`publish` 任务成功结束时状态可能为 `PUBLISHING`。请在 Portal 中确认状态为 `PUBLISHED`，并在宣布可用前检查公开下载。

运行工作流前，请配置以下仓库 Actions secrets：

- `MAVEN_CENTRAL_USERNAME` 和 `MAVEN_CENTRAL_PASSWORD`：Central Portal 用户令牌的用户名和密码。
- `SIGNING_KEY`：ASCII 装甲格式的 OpenPGP 私钥。
- `SIGNING_PASSWORD`：私钥的口令（如果有）。对于口令为空的密钥，请不要设置此 secret。

首次部署前，请将匹配的公钥发布到 Central 支持的密钥服务器，包括 `keyserver.ubuntu.com` 和 `keys.openpgp.org`。对于本次发布，仅上传到 Ubuntu 不足以通过 Portal 验证。

常规本地构建和 `publishToMavenLocal` 不需要签名凭据。CI 会设置 `releaseSigning=true`，因此如果无法完成签名，工作流就会失败。对应的本地 Portal 任务为 `./gradlew -PreleaseSigning=true publishAggregationToCentralPortal`，Central Portal 凭据、签名密钥及可选口令需通过受保护的 Gradle 环境提供。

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

同一个工作流依次运行两个任务。

1. `publish` 向两个仓库提交签名制品，输出版本号，直接从两个模块的 `build/nmcp/m2` 目录选取当前版本的核心库 JAR 和 Android AAR，保存为 `release-assets`。本地运行 `./gradlew nmcpZipAggregation` 即可查看这些文件，无需上传。
2. `release` 从同次运行下载 `release-assets`，使用 [softprops/action-gh-release](https://github.com/softprops/action-gh-release) 将 JAR 和 AAR 发布到 `v<version>`。发布说明包含两个 Maven 坐标、中英文文档链接和 GitHub 自动生成的变更记录。只有这个任务有仓库内容写权限。

缺少标签时，GitHub 为本次构建的提交创建标签。已有标签的指向保持不变。重跑时，softprops 可以发布草稿、更新发布说明和补齐缺失的附件，已有同名附件不会被覆盖。

如果 `publish` 已成功，只有 `release` 失败，处理问题后请在原运行中**单独重跑 `release`**，避免重复上传到 Maven。GitHub Release 附件可能先于 Central 开放下载。

## 故障排查

| 故障 | 检查项 |
|---|---|
| 找不到 SDK 包 | 使用上面完全一致的 SDK 包名称。 |
| 找不到公钥 | 确认可从受支持的密钥服务器检索到签名指纹。仅有私钥 Secret 不够。 |
| 签名失败 | 使用与已上传私钥匹配的口令。对于未加密保护的密钥，口令留空。 |
| CI 成功但下载返回 404 | 检查 Portal 部署状态。上传被接受与公开分发是两个独立阶段。 |
