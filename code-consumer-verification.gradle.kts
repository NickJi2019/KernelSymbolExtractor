import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.PublishingExtension
import groovy.json.JsonSlurper
import java.nio.file.Files
import java.util.zip.ZipFile
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository

// Build-only staging for the existing isolated consumer. This task never publishes.
gradle.projectsEvaluated {
    val pairs = listOf(project(":engine") to "mavenJava", project(":android") to "release")
    val stage = tasks.register("stageCodeConsumerArtifacts") {
        group = "verification"
        notCompatibleWithConfigurationCache("Reads generated publication metadata for local verification")
        for ((module, publication) in pairs) {
            dependsOn(module.tasks.named("generatePomFileFor${publication.replaceFirstChar(Char::uppercase)}Publication"))
            dependsOn(module.tasks.named("generateMetadataFileFor${publication.replaceFirstChar(Char::uppercase)}Publication"))
        }
        doLast {
            val repository = layout.buildDirectory.dir("code-consumer-repository").get().asFile
            val manifest = Properties()
            for ((module, publicationName) in pairs) {
                val publication = module.extensions.getByType<PublishingExtension>().publications.getByName(publicationName) as MavenPublication
                val prefix = "${publication.artifactId}-${publication.version}"
                val destination = File(repository, "${publication.groupId.replace('.', '/')}/${publication.artifactId}/${publication.version}")
                destination.mkdirs()
                val staged = mutableMapOf<String,File>()
                publication.artifacts.forEach { artifact ->
                    val classifier = artifact.classifier?.takeIf { it.isNotBlank() }?.let { "-$it" } ?: ""
                    val name = "$prefix$classifier.${artifact.extension}"
                    val target = File(destination,name)
                    if (classifier.isEmpty()) ZipFile(artifact.file).use { zip ->
                        val names = zip.entries().asSequence().map { it.name }.toList()
                        check(names.none { it.endsWith(".so") || it.endsWith(".dylib") || it.endsWith(".dll") || it.startsWith("jni/") }) { "Native runtime packaged" }
                        if (artifact.extension == "jar") {
                            check(names.none { it.startsWith("ghidra/") || it.startsWith("generic/") || it.startsWith("com/google/") || it.endsWith("/NativeBindings.class") })
                            check(zip.getEntry("io/github/nickji2019/kernelsymbolextractor/internal/sleigh/runtime/RawSleighRuntime.class") != null)
                            check(zip.getEntry("META-INF/kernel-symbol-extractor/sleigh/AARCH64.sla") != null)
                            check(zip.getEntry("META-INF/kernel-symbol-extractor/sleigh/legal/ghidra/LICENSE") != null)
                        }
                    }
                    artifact.file.copyTo(target,overwrite=true)
                    staged[name] = target
                    if (classifier.isEmpty()) {
                        manifest["${publication.artifactId}.gav"] = "${publication.groupId}:${publication.artifactId}:${publication.version}"
                        manifest["${publication.artifactId}.sha256"] = MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString("") { "%02x".format(it) }
                    }
                }
                val metadata = module.layout.buildDirectory.file("publications/$publicationName/module.json").get().asFile
                val json = JsonSlurper().parse(metadata) as Map<*,*>
                for (variant in json["variants"] as List<*>) {
                    for (entry in ((variant as Map<*,*>)["files"] as? List<*> ?: emptyList<Any>())) {
                        val item = entry as Map<*,*>
                        val name = item["url"] as String
                        check(name == item["name"] && '/' !in name && '\\' !in name)
                        val binary = staged[name] ?: error("Metadata references an unstaged artifact: $name")
                        check(binary.length() == (item["size"] as Number).toLong())
                        for ((key, algorithm) in mapOf("sha512" to "SHA-512", "sha256" to "SHA-256", "sha1" to "SHA-1", "md5" to "MD5")) {
                            check(item[key] == MessageDigest.getInstance(algorithm).digest(binary.readBytes()).joinToString("") { "%02x".format(it) }) {
                                "Metadata digest mismatch: $name/$key"
                            }
                        }
                    }
                }
                metadata.copyTo(File(destination,"$prefix.module"),overwrite=true)
                module.layout.buildDirectory.file("publications/$publicationName/pom-default.xml").get().asFile.copyTo(File(destination,"$prefix.pom"),overwrite=true)
            }
            File(repository,"current-build.properties").outputStream().use { manifest.store(it,"Local verification inputs; not a published release") }
        }
    }

    val signTasks = pairs.map { (module, publication) ->
        module.tasks.named("sign${publication.replaceFirstChar(Char::uppercase)}Publication")
    }
    stage.configure { mustRunAfter(signTasks) }
    val signed = tasks.register("verifySignedReleaseArtifacts") {
        group = "verification"
        description = "Verifies all staged publications against the pinned public signing identity; never uploads."
        notCompatibleWithConfigurationCache("Verifies generated signatures in a fresh public-only GnuPG home")
        dependsOn(stage)
        dependsOn(signTasks)
        doLast {
            check(providers.gradleProperty("releaseSigning").orNull == "true") { "Pass -PreleaseSigning=true" }
            val repository = layout.buildDirectory.dir("code-consumer-repository").get().asFile
            val verification = layout.buildDirectory.dir("signature-verification").get().asFile.apply { mkdirs() }
            val home = Files.createTempDirectory(verification.toPath(), "public-").toFile()
            val identity = Properties().apply { rootProject.file("gradle.properties").inputStream().use { load(it) } }
                .getProperty("signing.gnupg.keyName")
            val gpg = providers.gradleProperty("signing.gnupg.executable").orElse("gpg").get()
            fun runGpg(vararg args: String) = providers.exec {
                commandLine(listOf(gpg, "--no-options", "--homedir", home.absolutePath, "--batch", "--no-auto-key-retrieve") + args)
            }.standardOutput.asText.get()
            runGpg("--import", rootProject.file("gradle/release-signing-public.asc").absolutePath)
            val fingerprints = runGpg("--with-colons", "--list-keys").lineSequence()
                .filter { it.startsWith("fpr:") }.map { it.split(':')[9] }.toList()
            check(identity in fingerprints) { "Public signing certificate does not match the pinned identity" }
            var count = 0
            for ((module, publicationName) in pairs) {
                val publication = module.extensions.getByType<PublishingExtension>().publications.getByName(publicationName) as MavenPublication
                val prefix = "${publication.artifactId}-${publication.version}"
                val destination = File(repository, "${publication.groupId.replace('.', '/')}/${publication.artifactId}/${publication.version}")
                val files = publication.artifacts.associate { artifact ->
                    val classifier = artifact.classifier?.takeIf { it.isNotBlank() }?.let { "-$it" } ?: ""
                    "$prefix$classifier.${artifact.extension}" to artifact.file
                } + mapOf(
                    "$prefix.pom" to module.layout.buildDirectory.file("publications/$publicationName/pom-default.xml").get().asFile,
                    "$prefix.module" to module.layout.buildDirectory.file("publications/$publicationName/module.json").get().asFile,
                )
                check(files.size == 5) { "Expected binary, sources, API docs, POM and module metadata" }
                files.forEach { (name, source) ->
                    val signature = File(source.path + ".asc")
                    check(signature.isFile) { "Missing signature for $name" }
                    val staged = File(destination, name)
                    check(source.readBytes().contentEquals(staged.readBytes())) { "Staging changed $name" }
                    val status = runGpg("--status-fd", "1", "--verify", signature.absolutePath, staged.absolutePath)
                    check(status.lineSequence().any { line ->
                        val tokens = line.split(' ')
                        tokens.size >= 3 && tokens[0] == "[GNUPG:]" && tokens[1] == "VALIDSIG" &&
                            (tokens[2] == identity || tokens.last() == identity)
                    }) { "Signature identity mismatch for $name" }
                    signature.copyTo(File(destination, "$name.asc"), overwrite = true)
                    count++
                }
            }
            logger.lifecycle("Verified $count publication signatures against $identity")
        }
    }

    // Every remote Maven upload uses the same verification; local staging never depends on upload.
    allprojects {
        tasks.withType<PublishToMavenRepository>().configureEach { dependsOn(signed) }
        tasks.matching { it.name == "publishAggregationToCentralPortal" }.configureEach { dependsOn(signed) }
    }

    val javaConsumer = tasks.register<Exec>("verifyReleaseJavaConsumer") {
        group = "verification"
        description = "Runs the fixed Maven Java consumer in new empty Gradle home and project cache directories."
        notCompatibleWithConfigurationCache("Creates a fresh isolated build environment per invocation")
        dependsOn(stage)
        workingDir(rootDir)
        doFirst {
            val parent = layout.buildDirectory.dir("release-consumers").get().asFile.apply { mkdirs() }
            val run = Files.createTempDirectory(parent.toPath(), "java-").toFile()
            commandLine(rootProject.file("gradlew"), "--no-daemon", "--no-build-cache", "--no-configuration-cache",
                "--gradle-user-home", File(run, "gradle-home"), "--project-cache-dir", File(run, "project-cache"),
                "-p", rootProject.file("samples/java-consumer"), "-PkseVersion=${project.version}",
                "-PstagedRepository=${layout.buildDirectory.dir("code-consumer-repository").get().asFile}",
                "-Pkse.externalIsolatedJavaConsumerBuild=false", "verifyResolvedKseArtifacts", "test", "verifyExternalProviderAnalyzerContract")
            providers.gradleProperty("org.gradle.java.installations.paths").orNull?.let { args("-Porg.gradle.java.installations.paths=$it") }
        }
    }
    tasks.register<Exec>("verifyReleaseAndroidConsumer") {
        group = "verification"
        description = "Builds the fixed Maven release Android consumer in new empty Gradle home and project cache directories."
        notCompatibleWithConfigurationCache("Creates a fresh isolated build environment per invocation")
        dependsOn(stage)
        mustRunAfter(javaConsumer)
        workingDir(rootDir)
        doFirst {
            val parent = layout.buildDirectory.dir("release-consumers").get().asFile.apply { mkdirs() }
            val run = Files.createTempDirectory(parent.toPath(), "android-").toFile()
            rootProject.extra["kseAndroidConsumerRun"] = run
            commandLine(rootProject.file("gradlew"), "--no-daemon", "--no-build-cache", "--no-configuration-cache",
                "--gradle-user-home", File(run, "gradle-home"), "--project-cache-dir", File(run, "project-cache"),
                "-p", rootProject.file("samples/android-consumer"), "-PkseVersion=${project.version}",
                "-PstagedRepository=${layout.buildDirectory.dir("code-consumer-repository").get().asFile}",
                "verifyResolvedKseArtifacts", "assembleRelease", "assembleReleaseAndroidTest")
        }
    }
}
