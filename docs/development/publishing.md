# Publish to Maven Central and GitHub Packages

**English** · [简体中文](publishing_ZH.md)

The `Publish to Maven Central and GitHub Packages` GitHub Actions workflow can be run manually from
`main` or by pushing a `v<version>` tag that matches `VERSION_NAME` in
`gradle.properties`. GradleUp nmcp aggregates the signed engine and Android
publications into one Central Portal deployment and submits it for automatic publication. The `publish` job can finish at
`PUBLISHING`; confirm `PUBLISHED` in the Portal and check public downloads
before announcing availability.

Configure these repository Actions secrets before running the workflow:

- `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`: a Central Portal user
  token's username and password.
- `SIGNING_KEY`: the ASCII-armored OpenPGP private key.
- `SIGNING_PASSWORD`: the private key's passphrase, if it has one. Leave this
  secret unset for a key with an empty passphrase.

Publish the matching public key to a key server supported by Central before
the first deployment, including both `keyserver.ubuntu.com` and `keys.openpgp.org`. In the recorded 0.1.0
release, uploading to Ubuntu alone was not sufficient for Portal validation.

Normal local builds and `publishToMavenLocal` do not require signing
credentials. CI sets `releaseSigning=true`, so the workflow fails if signing
cannot be completed. The equivalent local Portal task is
`./gradlew -PreleaseSigning=true publishAggregationToCentralPortal`, with the
Central Portal credentials, signing key, and optional passphrase supplied
through a protected Gradle environment.

## Build and signing boundary

The [build guide](../../CONTRIBUTING.md) owns maintainer prerequisites and local consumer commands. The publishing workflow builds the two CLI ZIPs and delegates library builds, signatures and uploads to Gradle signing and maven-publish/nmcp. It runs no tests, check tasks, independent consumers or local test-repository publication. Ordinary main pushes and PRs do not trigger builds; only manual dispatch or v* tags trigger the release workflow. Missing keys or failed signing still fail a `releaseSigning=true` publication.

The default backend uses in-memory keys injected through a protected environment. Existing local GnuPG configuration can be selected with `-Pkse.signingBackend=gpg`. The project's pinned signing identity remains required; removing an extra check does not authorize a different key. `publishAllPublicationsToConsumerRepository` writes only a local test repository, separately from remote publication.

See the [master plan](../plan/MASTER-PLAN.md) for actual 1.0.0 status. These instructions do not establish a successful CI run, signature or upload.

## Confirm availability

Check the deployment in [Central Portal](https://central.sonatype.com/publishing/deployments).
Then check both the core JAR and Android AAR, plus their POMs, under
`https://repo.maven.apache.org/maven2/io/github/nickji2019/`.
Do not upload the same version again while a deployment is publishing.
A published version is immutable.

The workflow is defined in
[GitHub Actions](../../.github/workflows/publish-maven-central.yml).
Its SDK package name is `platforms;android-37.0` (not `platforms;android-37`).

## GitHub Packages

Both registries use the same Gradle build, version and signatures. GitHub
Packages hosts the Maven repository at
`https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor`. Only the
`publish` job receives `packages: write`. It uses the actor's username and
the built-in `GITHUB_TOKEN`, so no additional secret is needed.
Check both module versions on the [Packages page](https://github.com/NickJi2019/KernelSymbolExtractor/packages).
Downloading from GitHub Packages requires [read credentials](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry).
The public examples continue to use Maven Central.

The registries accept uploads independently. After a failure, check both
Central Portal and GitHub Packages before retrying. Avoid resubmitting an
accepted version. If only GitHub Packages is missing both modules, use the
original release commit, signing configuration and write credentials to run
`./gradlew -PreleaseSigning=true publishAllPublicationsToGitHubPackagesRepository`.
For a single missing module, prefix the task with `:engine:` or `:android:`.
Outside Actions, supply `GitHubPackagesUsername` and `GitHubPackagesPassword`
in your user-level Gradle configuration.

## GitHub Release

One `publish` job on `ubuntu-24.04` runs the release steps in order:

1. Build both CLI ZIPs with standard `:cli:distZip :cli-android:distZip` tasks.
2. Gradle signing/nmcp/maven-publish uploads the two signed libraries to Central and GitHub Packages.
3. [softprops/action-gh-release](https://github.com/softprops/action-gh-release) attaches the four files directly from the same workspace to `v<version>`, without cross-job artifact transfer. The publish job has both packages:write and contents:write; publishing credentials are injected only into the Maven upload step. There is no separate automatic build workflow.

| Attachment | Purpose | Maven publication |
|---|---|---|
| `kernel-symbol-extractor-<version>.jar` | Java/Kotlin library | Yes |
| `kernel-symbol-extractor-android-<version>.aar` | Android library | Yes, depends on the same engine version |
| `kse-<version>.zip` | JVM CLI, Java 17+ | No |
| `kse-android-<version>.zip` | Android shell CLI, API 31+ | No |

CLI modules have no `maven-publish` plugin or Maven publication; they are distributed as Release attachments. Both ZIPs use the same source build and version, without another packaging pipeline. To build only CLI attachments locally, run `./gradlew :cli:distZip :cli-android:distZip`. To inspect library publication bundles, run `./gradlew nmcpZipAggregation`. Neither command uploads artifacts. See the [CLI guide](../guides/cli.md) for usage.

Manual publication from main creates and pushes the fixed version tag before building or uploading. Runs from a version tag use that existing tag. If the version tag already exists, select it instead of recreating it from main. The Release step therefore uses an existing tag, avoiding the GITHUB_TOKEN workflow-permission restriction when main advances during a long build. On a rerun, softprops can publish a draft, update release notes and
add missing assets. It leaves attachments with matching names untouched.

If Maven uploads succeeded but the Release step failed, inspect both Maven registries first. Add missing attachments on the GitHub Release page instead of rerunning the entire publish job and resubmitting the same version. GitHub Release assets may be available before Central finishes publishing.

## Troubleshooting

| Failure | Check |
|---|---|
| SDK package not found | Use the exact SDK package name above. |
| Public key not found | Confirm the signing fingerprint is retrievable from the supported keyservers; a private-key Secret alone is not enough. |
| Signing fails | Use the passphrase matching the uploaded private key, or leave it empty for an unprotected key. |
| CI succeeds but downloads return 404 | Inspect the Portal deployment state; upload acceptance and public distribution are separate stages. |
