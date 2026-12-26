# Publish to Maven Central

**English** · [简体中文](publishing_ZH.md)

The `Publish Maven Central` GitHub Actions workflow can be run manually from
`main` or by pushing a `v<version>` tag that matches `VERSION_NAME` in
`gradle.properties`. GradleUp nmcp aggregates the signed engine and Android
publications into one Central Portal deployment and submits it for automatic publication. A successful workflow can end at
`PUBLISHING`; confirm `PUBLISHED` in the Portal and check public downloads
before announcing availability.

Configure these repository Actions secrets before running the workflow:

- `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`: a Central Portal user
  token's username and password.
- `SIGNING_KEY`: the ASCII-armored OpenPGP private key.
- `SIGNING_PASSWORD`: the private key's passphrase, if it has one. Leave this
  secret unset for a key with an empty passphrase.

Publish the matching public key to a key server supported by Central before
the first deployment, including both `keyserver.ubuntu.com` and `keys.openpgp.org`. For this
release, uploading to Ubuntu alone was not sufficient for Portal validation.

Normal local builds and `publishToMavenLocal` do not require signing
credentials. CI sets `releaseSigning=true`, so the workflow fails if signing
cannot be completed. The equivalent local Portal task is
`./gradlew -PreleaseSigning=true publishAggregationToCentralPortal`, with the
Central Portal credentials, signing key, and optional passphrase supplied
through a protected Gradle environment.

## Confirm availability

Check the deployment in [Central Portal](https://central.sonatype.com/publishing/deployments).
Then check both the core JAR and Android AAR, plus their POMs, under
`https://repo.maven.apache.org/maven2/io/github/nickji2019/`.
Do not upload the same version again while a deployment is publishing.
A published version is immutable.

The workflow is defined in
[GitHub Actions](../../.github/workflows/publish-maven-central.yml).
Its SDK package name is `platforms;android-37.0` (not `platforms;android-37`).

## GitHub Release

After nmcp succeeds, the Maven job saves the engine JAR, Android AAR and
version in the `release-assets` Actions artifact. [GitHub Release](../../.github/workflows/github-release.yml)
runs separately after a successful Maven workflow. It downloads those files
from that run and checks Central's POMs and published checksums before
attaching the original binaries to `v<version>` at the Maven run's commit.
The repository token creates missing tags without starting another Maven run.
A conflicting tag, draft or incomplete release requires manual inspection.

If Central is still distributing files after the bounded retries, rerun only
**GitHub Release**. You can also dispatch it from `main` with the successful
Maven run's numeric `run_id` while its artifact is retained. Do not rerun
the Maven upload for an already published version.

## Troubleshooting

| Failure | Check |
|---|---|
| SDK package not found | Use the exact SDK package name above. |
| Public key not found | Confirm the signing fingerprint is retrievable from the supported keyservers; a private-key Secret alone is not enough. |
| Signing fails | Use the passphrase matching the uploaded private key, or leave it empty for an unprotected key. |
| CI succeeds but downloads return 404 | Inspect the Portal deployment state; upload acceptance and public distribution are separate stages. |
