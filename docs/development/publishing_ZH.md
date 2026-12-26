# 发布到 Maven Central

[English](publishing.md) · **简体中文**

`Publish Maven Central` GitHub Actions 工作流可从 `main` 手动运行，也可通过推送与 `gradle.properties` 中 `VERSION_NAME` 匹配的 `v<version>` 标签来触发。GradleUp nmcp 会将已签名的核心库和 Android 发布内容汇总为一次 Central Portal 部署，并提交以自动发布。工作流成功结束时状态可能为 `PUBLISHING`。请在 Portal 中确认状态为 `PUBLISHED`，并在宣布可用前检查公开下载。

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

## GitHub Release

nmcp 成功后，Maven 任务会把核心库 JAR、Android AAR 和版本号保存为
`release-assets`。Maven 工作流成功结束后，[GitHub Release 工作流](../../.github/workflows/github-release.yml)
会从这次运行取出文件，检查 Central 上的 POM 和制品校验值，再把原始二进制文件附到
`v<version>` 对应的 Release。标签指向 Maven 发布时的提交。缺少标签时使用仓库内置令牌创建，
不会再次触发 Maven 工作流。遇到标签指向冲突、草稿或附件缺失时，先人工核对。

如果重试结束时 Central 仍在同步，只需重跑 **GitHub Release**。在 Actions 制品保留期内，
也可以从 `main` 手动运行该工作流，填写成功发布 Maven 的那次运行编号 `run_id`。
已发布的版本不要重新上传到 Maven。

## 故障排查

| 故障 | 检查项 |
|---|---|
| 找不到 SDK 包 | 使用上面完全一致的 SDK 包名称。 |
| 找不到公钥 | 确认可从受支持的密钥服务器检索到签名指纹。仅有私钥 Secret 不够。 |
| 签名失败 | 使用与已上传私钥匹配的口令。对于未加密保护的密钥，口令留空。 |
| CI 成功但下载返回 404 | 检查 Portal 部署状态。上传被接受与公开分发是两个独立阶段。 |
