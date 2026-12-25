import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import org.gradle.api.tasks.Delete
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Jar
import org.gradle.plugins.signing.SigningExtension
import org.gradle.work.DisableCachingByDefault
import org.w3c.dom.Element
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import javax.xml.parsers.SAXParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

@DisableCachingByDefault(because = "This task verifies filesystem state immediately before an isolated build or cleanup.")
abstract class VerifyExternalIsolatedJavaConsumerPathsTask : DefaultTask() {
    @get:Input
    abstract val approvedTargetPaths: ListProperty<String>

    @get:Input
    abstract val actualDeleteTargetPaths: ListProperty<String>

    @TaskAction
    fun verifyPaths() {
        val approvedRoot = Path.of("/Users/nickji/.codex/builds/KernelSymbolExtractor")
            .toAbsolutePath().normalize()
        val expectedTargets = listOf(
            approvedRoot.resolve("java-consumer-gradle-home"),
            approvedRoot.resolve("java-consumer-project-cache"),
            approvedRoot.resolve("java-consumer-build"),
        )
        val configuredTargets = approvedTargetPaths.get().map { Path.of(it).toAbsolutePath().normalize() }
        check(configuredTargets == expectedTargets) {
            "Configured external Java consumer paths $configuredTargets do not match $expectedTargets"
        }
        expectedTargets.forEach(::verifyNoSymlinksAndContainment)

        val rawDeleteTargets = actualDeleteTargetPaths.get()
            .map { Path.of(it).toAbsolutePath().normalize() }
        check(rawDeleteTargets.size == 1 && rawDeleteTargets.single() == expectedTargets.first()) {
            "cleanIsolatedJavaGradleHome raw targets $rawDeleteTargets do not exactly match ${expectedTargets.first()}"
        }
        val canonicalDeleteTargets = rawDeleteTargets.map(::canonicalizedAfterExistingAncestor)
        check(canonicalDeleteTargets == listOf(canonicalizedAfterExistingAncestor(expectedTargets.first()))) {
            "cleanIsolatedJavaGradleHome canonical targets $canonicalDeleteTargets do not exactly match the approved Gradle home"
        }
        logger.lifecycle(
            "External Java consumer path preflight passed; " +
                "projectCacheExists=${Files.exists(expectedTargets[1], LinkOption.NOFOLLOW_LINKS)}, " +
                "parentDeleteTargets=$canonicalDeleteTargets",
        )
    }

    private fun canonicalizedAfterExistingAncestor(path: Path): Path {
        val normalized = path.toAbsolutePath().normalize()
        var existing = normalized
        while (!Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.parent ?: error("No existing ancestor for $normalized")
        }
        val realExisting = existing.toRealPath()
        return realExisting.resolve(existing.relativize(normalized)).normalize()
    }

    private fun verifyNoSymlinksAndContainment(target: Path) {
        val normalized = target.toAbsolutePath().normalize()
        check(normalized.startsWith(Path.of("/Users/nickji/.codex/builds/KernelSymbolExtractor"))) {
            "External Java consumer path escapes its approved root: $normalized"
        }
        var cursor = normalized.root ?: error("Path is not absolute: $normalized")
        for (segment in normalized) {
            cursor = cursor.resolve(segment)
            check(!Files.isSymbolicLink(cursor)) { "Symbolic-link path component is not allowed: $cursor" }
            if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS) && cursor != normalized) {
                check(Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) {
                    "Non-directory ancestor for external Java consumer path: $cursor"
                }
            }
        }
        check(canonicalizedAfterExistingAncestor(normalized) == normalized) {
            "External Java consumer path resolves outside its approved location: $normalized"
        }
        if (Files.exists(normalized, LinkOption.NOFOLLOW_LINKS)) {
            check(Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
                "External Java consumer target must be absent or a directory: $normalized"
            }
            val allowedTopLevelEntries = when (normalized.fileName.toString()) {
                "java-consumer-gradle-home" -> setOf(
                    ".tmp", "caches", "daemon", "jdks", "kotlin", "native", "notifications", "workers", "wrapper",
                )
                "java-consumer-project-cache" -> setOf(
                    "9.7.0", "buildOutputCleanup", "caches", "checksums", "executionHistory", "fileHashes",
                    "gc.properties", "kotlin", "taskHistory", "transforms", "vcs-1",
                )
                "java-consumer-build" -> setOf(
                    "classes", "dependency-cache", "generated", "kotlin", "libs", "reports", "resources",
                    "test-results", "tmp",
                )
                else -> error("Unrecognized external Java consumer target: $normalized")
            }
            val topLevelEntries = Files.list(normalized).use { entries ->
                entries.map { it.fileName.toString() }.toList().sorted()
            }
            val unexpectedEntries = topLevelEntries.filterNot(allowedTopLevelEntries::contains)
            check(unexpectedEntries.isEmpty()) {
                "External Java consumer target contains entries outside the regenerable allowlist: " +
                    "$normalized -> $unexpectedEntries"
            }
            Files.walk(normalized).use { entries ->
                entries.forEach { entry ->
                    check(!Files.isSymbolicLink(entry)) { "Nested symbolic link is not allowed: $entry" }
                }
            }
            logger.lifecycle("External Java consumer target inventory: $normalized -> $topLevelEntries")
        }
    }
}

val externalJvmBuildOptIn = gradle.startParameter.projectProperties["kse.externalJvmBuild"]
require(externalJvmBuildOptIn == null || externalJvmBuildOptIn == "true" || externalJvmBuildOptIn == "false") {
    "Pass -Pkse.externalJvmBuild=true or -Pkse.externalJvmBuild=false on the Gradle command line."
}
val externalAndroidBuildOptIn = gradle.startParameter.projectProperties["kse.externalAndroidBuild"]
require(externalAndroidBuildOptIn == null || externalAndroidBuildOptIn == "true" || externalAndroidBuildOptIn == "false") {
    "Pass -Pkse.externalAndroidBuild=true or -Pkse.externalAndroidBuild=false on the Gradle command line."
}
val externalIsolatedJavaConsumerBuildOptIn =
    gradle.startParameter.projectProperties["kse.externalIsolatedJavaConsumerBuild"]
require(
    externalIsolatedJavaConsumerBuildOptIn == null ||
        externalIsolatedJavaConsumerBuildOptIn == "true" ||
        externalIsolatedJavaConsumerBuildOptIn == "false",
) {
    "Pass -Pkse.externalIsolatedJavaConsumerBuild=true or -Pkse.externalIsolatedJavaConsumerBuild=false on the Gradle command line."
}
val externalIsolatedJavaConsumerBuild = externalIsolatedJavaConsumerBuildOptIn == "true"
val approvedKernelSymbolExtractorCheckout =
    File("/Users/nickji/Documents/Program/Project/KernelSymbolExtractor").canonicalFile
if (externalIsolatedJavaConsumerBuild) {
    require(rootDir.canonicalFile == approvedKernelSymbolExtractorCheckout) {
        "External isolated Java consumer build opt-in is limited to the approved KernelSymbolExtractor checkout."
    }
}
if (externalJvmBuildOptIn == "true") {
    val approvedCheckout = File("/Users/nickji/Documents/Program/Project/KernelSymbolExtractor").canonicalFile
    require(rootDir.canonicalFile == approvedCheckout) {
        "External JVM build opt-in is limited to the approved KernelSymbolExtractor checkout."
    }
    val externalBuildRoot = File("/Users/nickji/.codex/builds/KernelSymbolExtractor")
    layout.buildDirectory.set(File(externalBuildRoot, "root"))
    project(":engine").layout.buildDirectory.set(File(externalBuildRoot, "engine"))
}
if (externalAndroidBuildOptIn == "true") {
    val approvedCheckout = File("/Users/nickji/Documents/Program/Project/KernelSymbolExtractor").canonicalFile
    require(rootDir.canonicalFile == approvedCheckout) {
        "External Android build opt-in is limited to the approved KernelSymbolExtractor checkout."
    }
    project(":android").layout.buildDirectory.set(
        File("/Users/nickji/.codex/builds/KernelSymbolExtractor/android"),
    )
}

@DisableCachingByDefault(because = "The identity intentionally observes Git state at execution time.")
abstract class GenerateBuildIdentityTask : DefaultTask() {
    @get:Input
    abstract val groupId: Property<String>

    @get:Input
    abstract val rootArtifactId: Property<String>

    @get:Input
    abstract val releaseVersion: Property<String>

    @get:Input
    abstract val releaseMode: Property<Boolean>

    @get:Input
    abstract val artifactIds: ListProperty<String>

    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    private fun String.jsonEscaped(): String = buildString {
        this@jsonEscaped.forEach { character ->
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(character)
            }
        }
    }

    private fun git(repository: File, vararg arguments: String): String? {
        val process =
            ProcessBuilder(listOf("git", "-C", repository.absolutePath) + arguments)
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }.trim()
        return if (process.waitFor() == 0) output else null
    }

    @TaskAction
    fun generate() {
        val repository = repositoryDirectory.get().asFile.canonicalFile
        val commit = git(repository, "rev-parse", "HEAD")
        val status = git(repository, "status", "--porcelain=v1", "--untracked-files=normal")
        val treeState = when {
            status == null -> "UNKNOWN"
            status.isEmpty() -> "CLEAN"
            else -> "DIRTY"
        }
        val version = releaseVersion.get()
        if (releaseMode.get()) {
            if (version.endsWith("-SNAPSHOT")) {
                throw GradleException("Release publication requires a non-SNAPSHOT VERSION_NAME.")
            }
            if (commit == null || treeState != "CLEAN") {
                throw GradleException("Release publication requires an identified clean Git tree.")
            }
        }

        val modules =
            artifactIds.get().sorted().joinToString(",\n") { artifactId ->
                "    {\"artifactId\":\"${artifactId.jsonEscaped()}\",\"version\":\"${version.jsonEscaped()}\"}"
            }
        val commitJson = commit?.let { "\"${it.jsonEscaped()}\"" } ?: "null"
        val identity =
            """
            {
              "schemaVersion":1,
              "groupId":"${groupId.get().jsonEscaped()}",
              "rootArtifactId":"${rootArtifactId.get().jsonEscaped()}",
              "version":"${version.jsonEscaped()}",
              "distributionKind":"${if (releaseMode.get()) "RELEASE" else "LOCAL"}",
              "sourceCommit":$commitJson,
              "sourceTreeState":"$treeState",
              "modules":[
            $modules
              ]
            }
            """.trimIndent() + "\n"

        val outputRoot = outputDirectory.get().asFile
        outputRoot.deleteRecursively()
        artifactIds.get().forEach { artifactId ->
            val output =
                File(
                    outputRoot,
                    "$artifactId/META-INF/kernel-symbol-extractor/$artifactId/build-identity.json",
                )
            output.parentFile.mkdirs()
            output.writeText(identity, StandardCharsets.UTF_8)
        }
    }
}

@DisableCachingByDefault(because = "This verifies the single pinned Capstone input for both platform wrappers.")
abstract class VerifySharedCapstoneProvenanceTask : DefaultTask() {
    @get:InputFile abstract val archive: RegularFileProperty
    @get:InputFile abstract val license: RegularFileProperty
    @get:InputFile abstract val lock: RegularFileProperty

    @TaskAction
    fun verify() {
        val pinned = Properties().apply { lock.get().asFile.inputStream().use { load(it) } }
        check(pinned.getProperty("tag") == "5.0.9" &&
            pinned.getProperty("peeledCommit") == "022575848782a4801fd150fdbc927effcbca0864") {
            "Capstone provenance lock does not identify the approved source"
        }
        fun digest(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(digest(archive.get().asFile) == pinned.getProperty("archiveSha256")) {
            "Capstone source archive differs from locked 5.0.9 tag archive"
        }
        check(digest(license.get().asFile) == pinned.getProperty("licenseSha256")) {
            "Capstone LICENSE.TXT differs from vendored source"
        }
    }
}

@DisableCachingByDefault(because = "This verifies detached signatures against the local OpenPGP keyring.")
abstract class VerifyGpgSignaturesTask : DefaultTask() {
    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    @get:Input
    abstract val gpgExecutable: Property<String>

    @get:Input
    abstract val expectedFingerprint: Property<String>

    @get:Input
    abstract val expectedSignatureCount: Property<Int>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val expected = expectedFingerprint.get().uppercase()
        val signatures = repository.walkTopDown().filter { it.isFile && it.name.endsWith(".asc") }.toList()
            .sortedBy { it.relativeTo(repository).invariantSeparatorsPath }
        check(signatures.size == expectedSignatureCount.get()) {
            "Found ${signatures.size} signatures, expected ${expectedSignatureCount.get()}."
        }

        signatures.forEach { signature ->
            val payload = File(signature.parentFile, signature.name.removeSuffix(".asc"))
            check(payload.isFile) { "Detached signature has no payload: ${signature.relativeTo(repository)}" }
            val process =
                ProcessBuilder(
                    gpgExecutable.get(),
                    "--batch",
                    "--status-fd=1",
                    "--verify",
                    signature.absolutePath,
                    payload.absolutePath,
                ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            check(process.waitFor() == 0) {
                "Invalid signature for ${payload.relativeTo(repository)}:\n$output"
            }
            val fingerprint =
                Regex("(?m)^\\[GNUPG:\\] VALIDSIG ([0-9A-Fa-f]+) ")
                    .find(output)
                    ?.groupValues
                    ?.get(1)
                    ?.uppercase()
            check(fingerprint == expected) {
                "Signature for ${payload.relativeTo(repository)} used fingerprint $fingerprint, expected $expected"
            }
        }
        logger.lifecycle("Verified ${signatures.size}/${signatures.size} signatures with fingerprint $expected")
    }
}

@DisableCachingByDefault(because = "This is a source and publication boundary assertion.")
abstract class VerifyNoCliSurfaceTask : DefaultTask() {
    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    @get:Input
    abstract val moduleNames: ListProperty<String>

    @get:Input
    abstract val artifactIds: ListProperty<String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val settings = File(repository, "settings.gradle.kts").readText()
        val expectedModules = moduleNames.get().toSet()
        val declaredModules =
            Regex("\"(:[A-Za-z0-9_-]+)\"")
                .findAll(settings)
                .map { it.groupValues[1].removePrefix(":") }
                .toSet()
        check(declaredModules == expectedModules) {
            "settings module set is $declaredModules, expected exactly $expectedModules"
        }
        expectedModules.forEach { module ->
            check(settings.contains("\":$module\"")) { "settings.gradle.kts does not include :$module" }
        }
        listOf("library", "capstone-android", "capstone-jvm", "cli").forEach { obsolete ->
            check(!File(repository, obsolete).exists()) { "Obsolete module directory remains: $obsolete" }
            check(!settings.contains("\":$obsolete\"")) { "Obsolete module remains in settings: :$obsolete" }
        }
        val retiredApiModule = File(repository, "api")
        check(!File(retiredApiModule, "build.gradle.kts").exists() &&
            retiredApiModule.resolve("src").walkTopDown().none { it.isFile && it.extension in setOf("java", "kt") }) {
            "Retired :api production/test source or build script remains."
        }

        val mainEntry = Regex("(?:fun\\s+main\\s*\\(|static\\s+void\\s+main\\s*\\()")
        expectedModules.forEach { module ->
            val moduleDirectory = File(repository, module)
            check(moduleDirectory.isDirectory) { "Missing module directory: $module" }
            val buildScript = File(moduleDirectory, "build.gradle.kts").readText()
            check(!Regex("(?:application|distribution)").containsMatchIn(buildScript)) {
                "CLI-capable plugin surface found in $module/build.gradle.kts"
            }
            moduleDirectory.resolve("src/main").takeIf(File::exists)?.walkTopDown()
                ?.filter { it.isFile && it.extension in setOf("java", "kt", "kts") }
                ?.forEach { source ->
                    check(!mainEntry.containsMatchIn(source.readText())) {
                        "Production main entry found in ${source.relativeTo(repository)}"
                    }
                }
        }
        val moduleArtifacts = moduleNames.get().zip(artifactIds.get()).toMap()
        moduleArtifacts.forEach { (module, artifactId) ->
            val buildScript = File(repository, "$module/build.gradle.kts").readText()
            check(buildScript.contains("artifactId = \"$artifactId\"")) {
                "$module does not publish the approved artifactId $artifactId"
            }
            check(!buildScript.contains("kernel-symbol-extractor-capstone")) {
                "$module retains an obsolete support publication"
            }
        }
    }
}

@DisableCachingByDefault(because = "This verifies the bytes in a local Maven repository.")
abstract class VerifyPublicationMetadataTask : DefaultTask() {
    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    @get:Input
    abstract val groupId: Property<String>

    @get:Input
    abstract val releaseVersion: Property<String>

    @get:Input
    abstract val signaturesRequired: Property<Boolean>

    init {
        outputs.upToDateWhen { false }
    }

    private fun directChildText(element: Element, name: String): String? {
        val children = element.childNodes
        for (index in 0 until children.length) {
            val child = children.item(index)
            if (child.nodeName == name) return child.textContent.trim()
        }
        return null
    }

    private fun archiveEntry(archive: File, entryName: String): ByteArray? {
        if (archive.extension == "jar") {
            return ZipFile(archive).use { zip ->
                zip.getEntry(entryName)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
            }
        }
        return ZipFile(archive).use { aar ->
            val classes = aar.getEntry("classes.jar") ?: return@use null
            val classesBytes = aar.getInputStream(classes).use { it.readBytes() }
            ZipInputStream(ByteArrayInputStream(classesBytes)).use { nested ->
                while (true) {
                    val entry = nested.nextEntry ?: break
                    if (entry.name == entryName) return@use nested.readBytes()
                }
                null
            }
        }
    }

    private fun archiveEntryNames(archive: File): List<String> {
        if (archive.extension == "jar") {
            return ZipFile(archive).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
        }
        return ZipFile(archive).use { aar ->
            val outer = aar.entries().asSequence().map { it.name }.toList()
            val classes = aar.getEntry("classes.jar") ?: return@use outer
            val classesBytes = aar.getInputStream(classes).use { it.readBytes() }
            val nested = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(classesBytes)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    nested += "classes.jar!/${entry.name}"
                }
            }
            outer + nested
        }
    }

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val version = releaseVersion.get()
        val expectedDependencies = linkedMapOf(
            "kernel-symbol-extractor" to emptyMap(),
            "kernel-symbol-extractor-android" to mapOf("kernel-symbol-extractor" to version),
            "kernel-symbol-extractor-jvm" to mapOf("kernel-symbol-extractor" to version),
        )
        val primaryExtensions =
            mapOf(
                "kernel-symbol-extractor" to "jar",
                "kernel-symbol-extractor-android" to "aar",
                "kernel-symbol-extractor-jvm" to "jar",
            )
        val conflictCopy = Regex("(?:^|/)[^/]+ (?:[2-9]|[1-9][0-9]+)(?:\\.[^/]*)?$")
        check(listOf("Name 2.class", "Name 10.class", "NOTICE 11").all(conflictCopy::containsMatchIn)) {
            "Filesystem conflict-copy matcher no longer covers expected suffixes."
        }
        check(!conflictCopy.containsMatchIn("Name 1.class")) {
            "Filesystem conflict-copy matcher rejects an original filename."
        }

        val groupDirectory = File(repository, groupId.get().replace('.', '/'))
        check(groupDirectory.isDirectory) { "Missing staged group directory: $groupDirectory" }
        val actualArtifacts = groupDirectory.listFiles().orEmpty().filter(File::isDirectory).map(File::getName).toSet()
        check(actualArtifacts == expectedDependencies.keys) {
            "Staged artifacts are $actualArtifacts, expected ${expectedDependencies.keys}"
        }
        check(groupDirectory.listFiles().orEmpty().map(File::getName).toSet() == expectedDependencies.keys) {
            "Staged group contains files or extra GAV entries: ${groupDirectory.listFiles().orEmpty().map(File::getName)}"
        }
        check(repository.walkTopDown().filter(File::isFile).all {
            it.toPath().startsWith(groupDirectory.toPath())
        }) { "Staging contains content outside the approved Maven group directory." }
        val expectedDirectories = buildSet {
            val repositoryPath = repository.absoluteFile.toPath().normalize()
            var directory = groupDirectory.absoluteFile
            while (directory.toPath().startsWith(repositoryPath)) {
                val directoryPath = directory.toPath().normalize()
                add(directoryPath)
                if (directoryPath == repositoryPath) break
                directory = directory.parentFile ?: break
            }
            expectedDependencies.keys.forEach { artifactId ->
                val artifactDirectory = File(groupDirectory, artifactId)
                add(artifactDirectory.absoluteFile.toPath().normalize())
                add(File(artifactDirectory, version).absoluteFile.toPath().normalize())
            }
        }
        val unexpectedDirectories = repository.walkTopDown()
            .filter(File::isDirectory)
            .map { it.absoluteFile.toPath().normalize() }
            .filterNot(expectedDirectories::contains)
            .toList()
        check(unexpectedDirectories.isEmpty()) {
            "Staging contains unapproved directories: $unexpectedDirectories"
        }

        val identities = linkedMapOf<String, ByteArray>()
        expectedDependencies.forEach { (artifactId, expectedInternalDependencies) ->
            val versionDirectory = File(groupDirectory, "$artifactId/$version")
            check(versionDirectory.isDirectory) { "Missing version directory for $artifactId:$version" }
            val artifactDirectory = versionDirectory.parentFile
            val artifactMetadataNames = setOf("maven-metadata.xml") +
                setOf("md5", "sha1", "sha256", "sha512").map { "maven-metadata.xml.$it" }
            val expectedArtifactRootNames = artifactMetadataNames + version
            check(artifactDirectory.listFiles().orEmpty().map(File::getName).toSet() == expectedArtifactRootNames) {
                "$artifactId artifact directory contains stale or unexpected entries: ${artifactDirectory.listFiles().orEmpty().map(File::getName)}"
            }
            val versionEntries = versionDirectory.listFiles().orEmpty()
            check(versionEntries.all(File::isFile)) {
                "$artifactId:$version contains non-file entries: ${versionEntries.filterNot(File::isFile).map(File::getName)}"
            }
            val files = versionEntries
            fun singlePayload(predicate: (File) -> Boolean, label: String): File {
                val matches = files.filter(predicate)
                check(matches.size == 1) { "$artifactId must have exactly one $label payload; found ${matches.map(File::getName)}" }
                return matches.single()
            }

            val primaryExtension = primaryExtensions.getValue(artifactId)
            val snapshotPrefix = if (version.endsWith("-SNAPSHOT")) {
                "$artifactId-${version.removeSuffix("-SNAPSHOT")}-\\d{8}\\.\\d{6}-\\d+"
            } else {
                Regex.escape("$artifactId-$version")
            }
            val payloadExtensions = listOf(primaryExtension, "sources.jar", "javadoc.jar", "pom", "module")
            val payloadsByExtension = payloadExtensions.associateWith { extension ->
                val classifier = when (extension) {
                    "sources.jar" -> "-sources"
                    "javadoc.jar" -> "-javadoc"
                    else -> ""
                }
                val pattern = Regex("^$snapshotPrefix$classifier\\.${Regex.escape(extension.substringAfterLast('.', extension))}$")
                singlePayload({ pattern.matches(it.name) }, "$extension payload")
            }
            val primary = payloadsByExtension.getValue(primaryExtension)
            val sources = payloadsByExtension.getValue("sources.jar")
            val javadoc = payloadsByExtension.getValue("javadoc.jar")
            val pom = payloadsByExtension.getValue("pom")
            val moduleMetadata = payloadsByExtension.getValue("module")
            if (artifactId == "kernel-symbol-extractor-jvm") {
                val sourceEntries = archiveEntryNames(sources).toSet()
                val expectedSourceEntries = setOf(
                    "decoder-shared/src/main/cpp/CMakeLists.txt",
                    "decoder-shared/src/main/cpp/decoder.cpp",
                    "decoder-shared/src/main/cpp/vendor/capstone-5.0.9.tar.gz",
                    "decoder-shared/src/main/cpp/vendor/capstone-5.0.9.properties",
                    "decoder-shared/src/main/resources/third-party/capstone/LICENSE.TXT",
                    "decoder-shared/src/main/resources/third-party/capstone/NOTICE",
                )
                check(sourceEntries.containsAll(expectedSourceEntries)) {
                    "$artifactId sources are missing shared decoder or Capstone provenance/legal entries: " +
                        (expectedSourceEntries - sourceEntries)
                }
            }
            if (artifactId == "kernel-symbol-extractor") {
                val internalBridgeDoc =
                    "io/github/nickji2019/kernelsymbolextractor/api/resource/PreparedResourcesAccess.html"
                check(internalBridgeDoc !in archiveEntryNames(javadoc)) {
                    "$artifactId Javadoc artifact exposes internal bridge documentation: $internalBridgeDoc"
                }
            }
            val conflictEntries = archiveEntryNames(primary).filter(conflictCopy::containsMatchIn)
            check(conflictEntries.isEmpty()) {
                "$artifactId primary artifact contains filesystem conflict copies: $conflictEntries"
            }
            val requiredPayloads = listOf(pom, moduleMetadata, sources, javadoc, primary)
            val checksumSuffixes = listOf("md5", "sha1", "sha256", "sha512")
            val metadataNames = listOf("maven-metadata.xml") +
                listOf("md5", "sha1", "sha256", "sha512").map { "maven-metadata.xml.$it" }
            val expectedNames = requiredPayloads.flatMap { payload ->
                checksumSuffixes.map { "${payload.name}.$it" } +
                    if (signaturesRequired.get()) listOf("${payload.name}.asc") else emptyList()
            }.toSet() + requiredPayloads.map(File::getName) + metadataNames
            check(files.map(File::getName).toSet() == expectedNames) {
                "$artifactId:$version files are ${files.map(File::getName).toSet()}, expected exactly $expectedNames"
            }
            requiredPayloads.forEach { payload ->
                listOf("md5" to "MD5", "sha1" to "SHA-1", "sha256" to "SHA-256", "sha512" to "SHA-512").forEach { (suffix, algorithm) ->
                    val checksumFile = File(payload.parentFile, "${payload.name}.$suffix")
                    val expected = MessageDigest.getInstance(algorithm).digest(payload.readBytes())
                        .joinToString("") { byte -> "%02x".format(byte) }
                    val tokens = checksumFile.readText().trim().split(Regex("\\s+"))
                    val actual = tokens.firstOrNull().orEmpty()
                    check(tokens.size == 1 || (tokens.size == 2 && tokens.last() == payload.name)) {
                        "Malformed $suffix checksum filename for ${payload.relativeTo(repository)}"
                    }
                    check(actual.equals(expected, ignoreCase = true)) {
                        "Incorrect $suffix checksum for ${payload.relativeTo(repository)}: $actual, expected $expected"
                    }
                }
                if (signaturesRequired.get()) {
                    check(File(payload.parentFile, "${payload.name}.asc").isFile) {
                        "Missing signature for ${payload.relativeTo(repository)}"
                    }
                }
            }

            val document =
                javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom).apply {
                    documentElement.normalize()
                }
            val pomText = pom.readText()
            listOf(
                "Nick Ji",
                "nickji2019@outlook.com",
                "NickJi2019",
                "Apache License, Version 2.0",
                "https://github.com/NickJi2019/KernelSymbolExtractor",
            ).forEach { required ->
                check(pomText.contains(required)) { "$artifactId POM is missing required metadata: $required" }
            }
            val dependencyNodes = document.getElementsByTagName("dependency")
            val pomInternalDependencies = linkedMapOf<String, String>()
            for (index in 0 until dependencyNodes.length) {
                val dependency = dependencyNodes.item(index) as Element
                if (directChildText(dependency, "groupId") == groupId.get()) {
                    val dependencyArtifact = directChildText(dependency, "artifactId") ?: error("Missing dependency artifactId")
                    val dependencyVersion = directChildText(dependency, "version") ?: error("Missing dependency version")
                    pomInternalDependencies[dependencyArtifact] = dependencyVersion
                }
            }
            check(pomInternalDependencies == expectedInternalDependencies) {
                "$artifactId POM internal dependencies are $pomInternalDependencies, expected $expectedInternalDependencies"
            }

            val metadataRoot = JsonSlurper().parse(moduleMetadata) as Map<*, *>
            val variants = metadataRoot["variants"] as? List<*> ?: emptyList<Any?>()
            val allModuleDependencies = mutableListOf<Map<*, *>>()
            variants.forEach { variantValue ->
                val variant = variantValue as? Map<*, *> ?: return@forEach
                val dependencies = variant["dependencies"] as? List<*> ?: emptyList<Any?>()
                dependencies.forEach { dependencyValue ->
                    val dependency = dependencyValue as? Map<*, *> ?: return@forEach
                    allModuleDependencies += dependency
                }
            }
            val internalVersionSets = linkedMapOf<String, MutableSet<String>>()
            allModuleDependencies.filter { it["group"]?.toString() == groupId.get() }.forEach { dependency ->
                val dependencyArtifact = dependency["module"]?.toString() ?: error("Missing module dependency name")
                val versionObject = dependency["version"] as? Map<*, *> ?: error("Missing module dependency version")
                val dependencyVersion = versionObject["requires"]?.toString() ?: error("Missing required module version")
                internalVersionSets.getOrPut(dependencyArtifact) { linkedSetOf() }.add(dependencyVersion)
            }
            internalVersionSets.forEach { (dependencyArtifact, versions) ->
                check(versions.size == 1) {
                    "$artifactId module metadata has inconsistent $dependencyArtifact versions across variants: $versions"
                }
            }
            val moduleInternalDependencies = internalVersionSets.mapValues { it.value.single() }
            check(moduleInternalDependencies == expectedInternalDependencies) {
                "$artifactId module metadata dependencies are $moduleInternalDependencies, expected $expectedInternalDependencies"
            }

            val identity =
                archiveEntry(
                    primary,
                    "META-INF/kernel-symbol-extractor/$artifactId/build-identity.json",
                )
            check(identity != null) { "$artifactId primary artifact has no embedded build identity" }
            check(archiveEntry(primary, "META-INF/kernel-symbol-extractor/$artifactId/LICENSE") != null) {
                "$artifactId primary artifact has no LICENSE"
            }
            check(archiveEntry(primary, "META-INF/kernel-symbol-extractor/$artifactId/NOTICE") != null) {
                "$artifactId primary artifact has no NOTICE"
            }
            if (artifactId == "kernel-symbol-extractor-jvm") {
                check(archiveEntry(primary, "META-INF/native/macos-aarch64/libkernel_symbol_extractor_decoder.dylib") != null) {
                    "JVM artifact has no macOS arm64 decoder resource"
                }
                check(archiveEntry(primary, "third-party/capstone/LICENSE.TXT") != null &&
                    archiveEntry(primary, "third-party/capstone/NOTICE") != null) {
                    "JVM artifact is missing Capstone license or notice"
                }
                check(archiveEntry(primary, "META-INF/services/io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder\$Factory") != null) {
                    "JVM artifact has no decoder factory service provider"
                }
            }
            identities[artifactId] = identity
        }

        val canonicalIdentity = identities.values.first()
        identities.forEach { (artifactId, identity) ->
            check(identity.contentEquals(canonicalIdentity)) { "$artifactId build identity differs from the release set" }
        }
        val identityJson = JsonSlurper().parseText(canonicalIdentity.toString(StandardCharsets.UTF_8)) as Map<*, *>
        check(identityJson["groupId"] == groupId.get()) { "Embedded identity groupId is wrong" }
        check(identityJson["version"] == version) { "Embedded identity version is wrong" }
        check("dependencyLockSha256" !in identityJson) { "Embedded identity retains a redundant lock digest" }
        val identityModules =
            (identityJson["modules"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("artifactId")?.toString() }.toSet()
        check(identityModules == expectedDependencies.keys) { "Embedded identity module set is $identityModules" }

        val nestedChecksum = Regex("\\.(?:md5|sha1|sha256|sha512)\\.(?:md5|sha1|sha256|sha512)$")
        check(repository.walkTopDown().none { it.isFile && nestedChecksum.containsMatchIn(it.name) }) {
            "Staging contains a checksum of another checksum."
        }
        check(repository.walkTopDown().none { it.isFile && (it.name.contains("capstone-") || it.name.contains("cli")) }) {
            "Obsolete support or CLI artifact exists in staging."
        }
    }
}

@DisableCachingByDefault(because = "This verifies that samples cannot bypass staged Maven coordinates.")
abstract class VerifyConsumerDefinitionsTask : DefaultTask() {
    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val expectedCoordinates =
            mapOf(
                "java-consumer" to "kernel-symbol-extractor-jvm",
                "android-consumer" to "kernel-symbol-extractor-android",
            )
        val sampleNames = File(repository, "samples").listFiles().orEmpty()
            .filter(File::isDirectory).map(File::getName).toSet()
        check(sampleNames == expectedCoordinates.keys) {
            "Isolated samples are $sampleNames, expected exactly ${expectedCoordinates.keys}"
        }
        expectedCoordinates.forEach { (sample, artifactId) ->
            val sampleDirectory = File(repository, "samples/$sample")
            check(sampleDirectory.isDirectory) { "Missing isolated sample: $sample" }
            val definitionFiles = listOf("settings.gradle.kts", "build.gradle.kts").map(sampleDirectory::resolve)
            definitionFiles.forEach { file -> check(file.isFile) { "Missing ${file.relativeTo(repository)}" } }
            val text = definitionFiles.joinToString("\n") { it.readText() }
            listOf("includeBuild", "dependencySubstitution", "mavenLocal()", "project(").forEach { forbidden ->
                check(!text.contains(forbidden)) { "$sample contains forbidden local resolution surface: $forbidden" }
            }
            check(text.contains("io.github.nickji2019:$artifactId:")) {
                "$sample does not consume the expected published coordinate"
            }
            check(text.contains("stagedRepository")) { "$sample does not declare the isolated staging repository" }
        }
    }
}

@DisableCachingByDefault(because = "This scans the approved Java object and engine source boundaries.")
abstract class VerifyObjectSourceBoundariesTask : DefaultTask() {
    @get:Internal
    abstract val repositoryDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    private fun productionSources(root: File): List<File> =
        root.takeIf(File::isDirectory)
            ?.walkTopDown()
            ?.filter { it.isFile && it.extension in setOf("java", "kt") }
            ?.toList()
            .orEmpty()
            .sortedBy(File::getPath)

    private fun reject(files: List<File>, repository: File, label: String, pattern: Regex) {
        files.forEach { source ->
            check(!pattern.containsMatchIn(source.readText(StandardCharsets.UTF_8))) {
                "$label found in ${source.relativeTo(repository).invariantSeparatorsPath}"
            }
        }
    }

    private fun hasForbiddenApiPersistenceType(sourcePath: String, contents: String): Boolean {
        val pattern = Regex(
            "(?:java\\.io\\.File|java\\.nio\\.file\\.Path|java\\.net\\.URI|ParcelFileDescriptor|" +
                "Parcelable|Serializable|byte\\s*\\[\\]|ByteArray|kotlin\\.|android\\.|com\\.sun\\.jna|capstone)",
            RegexOption.IGNORE_CASE,
        )
        val approvedPath = "engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/fact/FactValue.java"
        if (sourcePath != approvedPath) return pattern.containsMatchIn(contents)

        val blockRegex = Regex("(?s)    final class DeviceTreePropertyValue implements FactValue \\{.*?\\n    \\}")
        val block = blockRegex.find(contents)?.value ?: return pattern.containsMatchIn(contents)
        val arrays = Regex("byte\\s*\\[\\]").findAll(block).count()
        val approvedArrayUses = listOf(
            "private final byte[] bytes;",
            "public DeviceTreePropertyValue(String path, String propertyName, byte[] bytes) {",
            "public byte[] bytes() { return bytes.clone(); }",
        )
        if (arrays != approvedArrayUses.size || approvedArrayUses.any { it !in block })
            return true
        val sanitizedBlock = block.replace("byte[]", "ApprovedRawPropertyBytes")
        val remainder = contents.replaceRange(blockRegex.find(contents)!!.range, sanitizedBlock)
        return pattern.containsMatchIn(remainder)
    }

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val apiRoot = File(repository, "engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api")
        val engineRoot = File(repository, "engine/src/main/kotlin")
        val engineJavaRoot = File(repository, "engine/src/main/java")
        val androidRoot = File(repository, "android/src/main")
        val apiSources = productionSources(apiRoot)
        val engineSources = productionSources(engineRoot) + productionSources(engineJavaRoot).filterNot {
            it.toPath().startsWith(apiRoot.toPath())
        }
        val allSources = apiSources + engineSources

        check(apiSources.isNotEmpty()) { "API source set is empty." }
        check(engineSources.isNotEmpty()) { "Engine source set is empty." }
        val androidSources = productionSources(androidRoot)
        check(androidSources.map { it.name } == listOf(
            "AndroidBtfConversions.java", "AndroidBtfProvider.java",
            "AndroidKernelExtractors.java", "AndroidStaticDataProvider.java", "AndroidSymbolProvider.java",
            "AndroidDecoderFactory.java", "AndroidNativeLoader.java")) {
            "Android production sources must match the approved provider surface."
        }
        val sharedDecoderRoot = File(repository, "decoder-shared/src/main/java")
        check(productionSources(sharedDecoderRoot).map { it.name } == listOf("CapstoneAarch64Decoder.java")) {
            "Shared decoder production Java must contain only CapstoneAarch64Decoder.java."
        }
        val jvmRoot = File(repository, "jvm/src/main/java")
        check(productionSources(jvmRoot).map { it.name }.sorted() ==
            listOf("JvmDecoderFactory.java", "JvmNativeLoader.java")) {
            "JVM production Java must match the approved factory and loader."
        }
        listOf("commonMain", "commonTest", "androidMain", "jvmMain", "nativeMain").forEach { sourceSet ->
            check(repository.walkTopDown().none { it.isDirectory && it.name == sourceSet }) {
                "KMP source set is forbidden: $sourceSet"
            }
        }

        reject(allSources, repository, "CLI entry point", Regex("(?:fun\\s+main\\s*\\(|static\\s+void\\s+main\\s*\\()"))
        val apiRootPath = apiRoot.relativeTo(repository).invariantSeparatorsPath
        check(hasForbiddenApiPersistenceType(
            "$apiRootPath/Other.java",
            "public final class Other { public byte[] bytes() { return null; } }",
        )) { "API boundary guard failed to reject an unapproved byte array accessor." }
        val mutatedFactValue = """
            package io.github.nickji2019.kernelsymbolextractor.api;
            public sealed interface FactValue {
                final class DeviceTreePropertyValue implements FactValue {
                    private final String path;
                    private final String propertyName;
                    private final byte[] bytes;
                    public DeviceTreePropertyValue(String path, String propertyName, byte[] bytes) {
                        this.path = path;
                        this.propertyName = propertyName;
                        this.bytes = bytes.clone();
                    }
                    public byte[] bytes() { return bytes.clone(); }
                    private final java.io.File forbidden;
                }
            }
        """.trimIndent()
        check(hasForbiddenApiPersistenceType(
            "$apiRootPath/fact/FactValue.java", mutatedFactValue,
        )) { "API boundary guard failed to reject a forbidden type inside the approved raw-byte value." }
        apiSources.forEach { source ->
            val sourcePath = source.relativeTo(repository).invariantSeparatorsPath
            check(!hasForbiddenApiPersistenceType(sourcePath, source.readText(StandardCharsets.UTF_8))) {
                "Persistence or platform type in the Java API found in $sourcePath"
            }
        }
        reject(
            apiSources,
            repository,
            "Codec, serializer, exporter, or public callback SPI in the Java API",
            Regex(
                "(?:jackson|gson|kotlinx\\.serialization|protobuf|" +
                    "(?:class|interface|object)\\s+\\w*(?:Codec|Serializer|Exporter)\\b|" +
                    "public\\s+(?:fun\\s+)?interface\\s+(?:EvidenceProvider|.*Callback|.*Listener))",
                RegexOption.IGNORE_CASE,
            ),
        )
        reject(
            engineSources,
            repository,
            "Platform, product, profile, or native implementation in the engine",
            Regex(
                "(?:android\\.|ghostlock|CVE-[0-9]|\\bprofile\\b|capstone|com\\.sun\\.jna|" +
                    "System\\.loadLibrary|external\\s+fun|native\\s+[A-Za-z_$]|java\\.lang\\.foreign|sun\\.misc\\.Unsafe)",
                RegexOption.IGNORE_CASE,
            ),
        )

        listOf("Extractor.java", "ExtractionSession.java", "EngineBridge.java").forEach { forbidden ->
            check(apiRoot.walkTopDown().none { it.isFile && it.name == forbidden }) {
                "Forbidden public API type: $forbidden"
            }
        }
        check(apiSources.any { it.name == "KernelEvidenceProvider.java" } &&
            apiSources.none { it.name == "KernelSymbolExtractor.java" }) {
            "The blocking Java provider interface is missing or the old extractor remains."
        }
        val bridgeReference = "io.github.nickji2019.kernelsymbolextractor.internal.bridge"
        val unapprovedBridgeUsers = (apiSources.filterNot {
            it.invariantSeparatorsPath.endsWith("/api/resource/PreparedResourcesAccess.java") ||
                it.invariantSeparatorsPath.endsWith("/api/internal/PreparedStaticDataReportValidator.java")
        } + engineSources.filterNot {
            it.invariantSeparatorsPath.contains("/internal/bridge/") ||
                it.invariantSeparatorsPath.endsWith("/internal/provider/code/CodeScanCoordinator.kt") ||
                it.invariantSeparatorsPath.endsWith("/internal/provider/code/CodeCallArgumentCoordinator.kt") ||
                it.invariantSeparatorsPath.endsWith("/KernelExtractors.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelAnalyzer.java") ||
                it.invariantSeparatorsPath.endsWith("/internal/provider/code/CodeRuleCoordinator.java") ||
                it.invariantSeparatorsPath.endsWith("/internal/provider/devicetree/PreparedDeviceTreeProvider.java") ||
                it.invariantSeparatorsPath.endsWith("/internal/provider/code/CodePatternRuntime.kt") ||
                it.invariantSeparatorsPath.endsWith("/KernelBtfConversions.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelScan.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelResources.java") ||
                it.invariantSeparatorsPath.endsWith("/api/internal/PreparedStaticDataReportValidator.java")
        } + repository.resolve("samples").walkTopDown().filter {
            it.isFile && it.invariantSeparatorsPath.contains("/src/main/") &&
                it.extension in setOf("java", "kt")
        }.toList()).filter { bridgeReference in it.readText() }
        check(unapprovedBridgeUsers.isEmpty()) {
            "API, consumers, and unapproved engine sources must not use internal.bridge: $unapprovedBridgeUsers"
        }
        val bridgedAndroidEntries = setOf(
            "AndroidBtfConversions.java",
        )
        check(androidSources.filter { it.name in bridgedAndroidEntries }
            .all { bridgeReference in it.readText() }) {
            "Android BTF conversions must use the engine bridge."
        }
        check(androidSources.single { it.name == "AndroidBtfProvider.java" }
            .readText().contains("KernelExtractors.btf()") &&
            androidSources.single { it.name == "AndroidSymbolProvider.java" }
                .readText().contains("KernelExtractors.symbols()")) {
            "Android BTF and Symbol provider facades must delegate to public KernelExtractors factories."
        }
        check(androidSources.single { it.name == "AndroidKernelExtractors.java" }
            .readText().let { source ->
                source.contains("KernelScan.scanCodeInternal(") ||
                    source.contains("KernelScan.analyzeCodeCallArgumentInternal(")
            }) {
            "Android Code facades must enter the shared engine scan owner."
        }
        listOf("c", "cc", "cpp", "cxx", "h", "hpp").forEach { extension ->
            check(repository.walkTopDown().none { file ->
                file.isFile && file.extension == extension &&
                    file.invariantSeparatorsPath.contains("/src/main/") &&
                    file.relativeTo(repository).invariantSeparatorsPath != "decoder-shared/src/main/cpp/decoder.cpp"
            }) { "Native production source is outside the approved Android JNI adapter." }
        }

        logger.lifecycle(
            "Verified source boundaries across ${apiSources.size} API and ${engineSources.size} engine files.",
        )
    }
}

@DisableCachingByDefault(because = "This checks the current debug APK and its platform calls.")
abstract class VerifyAndroidApisTask : DefaultTask() {
    @get:InputDirectory abstract val apkDirectory: DirectoryProperty
    @get:InputFile abstract val dexDump: RegularFileProperty
    @get:InputFile abstract val apiVersions: RegularFileProperty

    companion object {
        private val numberedSuffix = Regex(""" [0-9]+\z""")

        fun checkEntryNames(apkName: String, entries: Sequence<ZipEntry>) {
            // Numbered copies have distinct ZIP paths, even when both originals and copies are present.
            val numbered = entries.filterNot { it.isDirectory }.map { it.name }.filter { path ->
                val name = path.substringAfterLast('/')
                numberedSuffix.containsMatchIn(name) || numberedSuffix.containsMatchIn(name.substringBeforeLast('.'))
            }.sorted().toList()
            check(numbered.isEmpty()) {
                "Numbered files in $apkName:\n" + numbered.joinToString("\n")
            }
        }
    }

    @TaskAction
    fun verify() {
        val dir = apkDirectory.get().asFile
        val metadata = JsonSlurper().parse(dir.resolve("output-metadata.json")) as Map<*, *>
        val minApi = (metadata["minSdkVersionForDexing"] as Number).toInt()
        val element = (metadata["elements"] as List<*>).single() as Map<*, *>
        val apk = dir.resolve(element["outputFile"] as String)
        check(apk.parentFile == dir && apk.extension == "apk" && apk.isFile && minApi > 0)
        ZipFile(apk).use { checkEntryNames(apk.name, it.entries().asSequence()) }

        // Only inspect platform calls made by our code, after D8 has rewritten the bytecode.
        val calls = mutableMapOf<String, MutableSet<String>>()
        val owner = Regex("""^\s*Class descriptor\s*:\s*'L([^;]+);'""")
        val invoke = Regex("""\}, L((?:java|javax|android|dalvik)/[^;]+);\.([^:]+):(\([^ ]+) """)
        var caller: String? = null
        val process = ProcessBuilder(dexDump.get().asFile.absolutePath, "-d", apk.absolutePath)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if ("Class descriptor" in line && line.trimStart().startsWith("Class descriptor")) {
                        caller = owner.find(line)?.groupValues?.get(1)
                            ?.takeIf { it.startsWith("io/github/nickji2019/kernelsymbolextractor/") }
                    } else if (caller != null && ": invoke-" in line) {
                        val (type, method, descriptor) = invoke.find(line)?.destructured ?: continue
                        calls.getOrPut("$type.$method$descriptor") { mutableSetOf() }.add(caller)
                    }
                }
            }
            check(process.waitFor() == 0) { "dexdump failed for ${apk.name}" }
        } finally {
            if (process.isAlive) process.destroyForcibly().waitFor()
        }

        // SDK entries use class defaults when a method has no explicit introduction level.
        val since = mutableMapOf<String, String>()
        val parser = SAXParserFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newSAXParser()
        parser.parse(apiVersions.get().asFile, object : DefaultHandler() {
            private var type = ""
            private var classApi = ""
            override fun startElement(uri: String, local: String, tag: String, attrs: Attributes) {
                when (tag) {
                    "class" -> {
                        type = attrs.getValue("name")
                        classApi = attrs.getValue("since") ?: "1"
                    }
                    "method" -> {
                        val key = "$type.${attrs.getValue("name")}"
                        if (key in calls) since[key] = attrs.getValue("since") ?: classApi
                    }
                }
            }
        })
        check(since.isNotEmpty()) { "No KSE platform calls matched SDK data for ${apk.name}" }
        logger.lifecycle("${apk.name} minSdk=$minApi, distinct platform methods: " +
            "${since.size} exact matches, ${calls.size - since.size} without exact SDK entries")
        val newer = since.filterValues { it.toBigDecimal() > minApi.toBigDecimal() }
        check(newer.isEmpty()) {
            "Platform calls newer than API $minApi in ${apk.name}:\n" +
                newer.toSortedMap().entries.joinToString("\n") { (method, api) ->
                    "API $api $method from ${calls.getValue(method).sorted().joinToString()}"
                }
        }
    }
}

@DisableCachingByDefault(because = "This invokes the selected JDK's jdeps tool on the built API artifact.")
abstract class VerifyApiJdepsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apiJar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jdepsExecutable: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun verify() {
        val jar = apiJar.get().asFile
        val apiClasses =
            ZipFile(jar).use { archive ->
                archive.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("io/github/nickji2019/kernelsymbolextractor/api/") && it.name.endsWith(".class") }
                    .map { entry -> entry.name to archive.getInputStream(entry).use { it.readBytes() } }
                    .toList()
            }
        check(apiClasses.isNotEmpty()) { "Main JAR contains no Java API classes: ${jar.name}" }
        val apiOnlyJar = File(jar.parentFile.parentFile, "tmp/verify-api-jdeps/api-classes.jar")
        apiOnlyJar.parentFile.mkdirs()
        JarOutputStream(apiOnlyJar.outputStream()).use { output ->
            apiClasses.forEach { (name, bytes) ->
                output.putNextEntry(JarEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
        val missingProcess =
            ProcessBuilder(
                jdepsExecutable.get().asFile.absolutePath,
                "--multi-release",
                "17",
                "--missing-deps",
                apiOnlyJar.absolutePath,
            ).redirectErrorStream(true).start()
        val missingOutput = missingProcess.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        check(missingProcess.waitFor() == 0 && missingOutput.isBlank()) {
            "Public Java API has unresolved class dependencies:\n$missingOutput"
        }
        val process =
            ProcessBuilder(
                jdepsExecutable.get().asFile.absolutePath,
                "--multi-release",
                "17",
                "--print-module-deps",
                apiOnlyJar.absolutePath,
            ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        check(process.waitFor() == 0) { "jdeps failed for ${jar.name}:\n$output" }

        val targets =
            output.lineSequence()
                .flatMap { it.split(',').asSequence() }
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toSet()
        check(targets == setOf("java.base")) {
            "Public Java API classes must depend only on java.base; jdeps targets were $targets:\n$output"
        }
        listOf("kotlin", "coroutines", "android", "jna", "capstone").forEach { forbidden ->
            check(!output.contains(forbidden, ignoreCase = true)) {
                "The API JAR exposes forbidden dependency '$forbidden':\n$output"
            }
        }
        logger.lifecycle("Verified ${jar.name} has only the java.base module dependency.")
    }
}

val frozenGroupId = "io.github.nickji2019"
val frozenSigningFingerprint = "C69DF4389839222BDC89891D2431E67A03D11018"
val groupValue = providers.gradleProperty("GROUP").get()
val versionValue = providers.gradleProperty("VERSION_NAME").get()
val releaseBuild = providers.gradleProperty("release").map(String::toBoolean).orElse(false).get()
val signingRehearsal = providers.gradleProperty("signingRehearsal").map(String::toBoolean).orElse(false).get()
if (signingRehearsal && versionValue.endsWith("-SNAPSHOT")) {
    throw GradleException("Signed rehearsal requires a non-SNAPSHOT VERSION_NAME.")
}
val signingRequired = releaseBuild || signingRehearsal
val useGpgSignatory = providers.environmentVariable("KSE_SIGNING_USE_GPG").orNull.equals("true", ignoreCase = true)
val releaseModuleArtifacts =
    linkedMapOf(
        "engine" to "kernel-symbol-extractor",
        "android" to "kernel-symbol-extractor-android",
        "jvm" to "kernel-symbol-extractor-jvm",
    )
val releaseArtifacts = releaseModuleArtifacts.values.toList()

if (groupValue != frozenGroupId) {
    throw GradleException("GROUP must remain the verified Maven namespace $frozenGroupId.")
}
val configuredGpgKeyName = providers.gradleProperty("signing.gnupg.keyName").orNull
if (configuredGpgKeyName != frozenSigningFingerprint) {
    throw GradleException("signing.gnupg.keyName must remain the frozen full fingerprint $frozenSigningFingerprint.")
}

if (releaseBuild && versionValue.endsWith("-SNAPSHOT")) {
    throw GradleException("Release publication requires a non-SNAPSHOT VERSION_NAME.")
}

allprojects {
    group = groupValue
    version = versionValue
}

val repositoryBuildDirectory = layout.projectDirectory.dir("build")
val stagingRepository = repositoryBuildDirectory.dir("staging-deploy")
val generatedBuildIdentity = layout.buildDirectory.dir("generated/build-identity")
val generatedLegalResources = layout.buildDirectory.dir("generated/legal-resources")
val sharedCapstoneArchive = layout.projectDirectory.file("decoder-shared/src/main/cpp/vendor/capstone-5.0.9.tar.gz")
val sharedCapstoneLicense = layout.projectDirectory.file("decoder-shared/src/main/resources/third-party/capstone/LICENSE.TXT")
val sharedCapstoneLock = layout.projectDirectory.file("decoder-shared/src/main/cpp/vendor/capstone-5.0.9.properties")

val verifySharedCapstoneProvenance = tasks.register<VerifySharedCapstoneProvenanceTask>("verifySharedCapstoneProvenance") {
    group = "verification"
    description = "Verifies the one Capstone archive, source pin, and license used by Android and JVM."
    archive.set(sharedCapstoneArchive)
    license.set(sharedCapstoneLicense)
    lock.set(sharedCapstoneLock)
}

val prepareStagingRepository = tasks.register<Delete>("prepareStagingRepository") {
    delete(stagingRepository)
}

val prepareLegalResources = tasks.register<Sync>("prepareLegalResources") {
    releaseArtifacts.forEach { artifactId ->
        from(layout.projectDirectory.file("LICENSE")) {
            into("$artifactId/META-INF/kernel-symbol-extractor/$artifactId")
        }
        from(layout.projectDirectory.file("NOTICE")) {
            into("$artifactId/META-INF/kernel-symbol-extractor/$artifactId")
        }
    }
    into(generatedLegalResources)
}

val generateBuildIdentity = tasks.register<GenerateBuildIdentityTask>("generateBuildIdentity") {
    groupId.set(groupValue)
    rootArtifactId.set("kernel-symbol-extractor")
    releaseVersion.set(versionValue)
    releaseMode.set(signingRequired)
    artifactIds.set(releaseArtifacts)
    repositoryDirectory.set(layout.projectDirectory)
    outputDirectory.set(generatedBuildIdentity)
}

subprojects {
    tasks.withType<Jar>().configureEach {
        dependsOn(generateBuildIdentity, prepareLegalResources)
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        from(rootProject.file("LICENSE")) { into("META-INF") }
        from(rootProject.file("NOTICE")) { into("META-INF") }
    }

    pluginManager.withPlugin("maven-publish") {
        val publishing = extensions.getByType<PublishingExtension>()
        publishing.repositories.maven {
            name = "staging"
            url = stagingRepository.asFile.toURI()
        }
        publishing.publications.withType<MavenPublication>().configureEach {
            val publication = this
            pom {
                name.set(project.provider {
                    when (publication.artifactId) {
                        "kernel-symbol-extractor" -> "Kernel Symbol Extractor"
                        "kernel-symbol-extractor-android" -> "Kernel Symbol Extractor Android"
                        "kernel-symbol-extractor-jvm" -> "Kernel Symbol Extractor JVM"
                        else -> "Kernel Symbol Extractor ${project.name}"
                    }
                })
                description.set("Object-only kernel symbol evidence extraction components for Java consumers.")
                url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
                inceptionYear.set("2026")
                licenses {
                    license {
                        name.set("Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        distribution.set("repo")
                    }
                }
                developers {
                    developer {
                        id.set("nickji2019")
                        name.set("Nick Ji")
                        email.set("nickji2019@outlook.com")
                        url.set("https://github.com/NickJi2019")
                        organization.set("NickJi2019")
                        organizationUrl.set("https://github.com/NickJi2019")
                    }
                }
                organization {
                    name.set("NickJi2019")
                    url.set("https://github.com/NickJi2019")
                }
                scm {
                    connection.set("scm:git:git://github.com/NickJi2019/KernelSymbolExtractor.git")
                    developerConnection.set("scm:git:ssh://github.com/NickJi2019/KernelSymbolExtractor.git")
                    url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
                }
                issueManagement {
                    system.set("GitHub")
                    url.set("https://github.com/NickJi2019/KernelSymbolExtractor/issues")
                }
            }
        }

        pluginManager.apply("signing")
        val signing = extensions.getByType<SigningExtension>()
        signing.isRequired = signingRequired
        val inMemoryKey = providers.environmentVariable("KSE_SIGNING_KEY").orNull
        if (useGpgSignatory) {
            signing.useGpgCmd()
        } else if (inMemoryKey != null) {
            signing.useInMemoryPgpKeys(
                providers.environmentVariable("KSE_SIGNING_KEY_ID").orNull,
                inMemoryKey,
                providers.environmentVariable("KSE_SIGNING_PASSWORD").orNull,
            )
        }
        publishing.publications.withType<MavenPublication>().configureEach {
            signing.sign(this)
        }

        tasks.withType<org.gradle.plugins.signing.Sign>().configureEach {
            enabled = signingRequired
        }
        tasks.withType<PublishToMavenRepository>().configureEach {
            mustRunAfter(prepareStagingRepository)
        }
    }
}

val publishAllPublicationsToStagingRepository = tasks.register("publishAllPublicationsToStagingRepository") {
    group = "publishing"
    description = "Publishes the atomic release set to the clean local staging repository."
    dependsOn(prepareStagingRepository)
    dependsOn(
        subprojects.map { subproject ->
            subproject.tasks.matching { it.name == "publishAllPublicationsToStagingRepository" }
        },
    )
}

val verifyGpgSignatures = tasks.register<VerifyGpgSignaturesTask>("verifyGpgSignatures") {
    group = "verification"
    description = "Cryptographically verifies every staged signature and its exact release-key fingerprint."
    dependsOn(publishAllPublicationsToStagingRepository)
    repositoryDirectory.set(stagingRepository)
    gpgExecutable.set(providers.gradleProperty("signing.gnupg.executable").orElse("gpg"))
    expectedFingerprint.set(frozenSigningFingerprint)
    expectedSignatureCount.set(releaseArtifacts.size * 5)
}

val verifyPublicationMetadata = tasks.register<VerifyPublicationMetadataTask>("verifyPublicationMetadata") {
    group = "verification"
    description = "Verifies the exact staged release set and its dependency graph."
    dependsOn(publishAllPublicationsToStagingRepository)
    repositoryDirectory.set(stagingRepository)
    groupId.set(groupValue)
    releaseVersion.set(versionValue)
    signaturesRequired.set(signingRequired)
    if (signingRequired) {
        dependsOn(verifyGpgSignatures)
    }
}

tasks.register<VerifyNoCliSurfaceTask>("verifyNoCliSurface") {
    group = "verification"
    description = "Checks the approved modules and rejects retired modules, CLI entry points, and CLI plugins."
    repositoryDirectory.set(layout.projectDirectory)
    moduleNames.set(releaseModuleArtifacts.keys.toList())
    artifactIds.set(releaseArtifacts)
}

val verifyObjectSourceBoundaries = tasks.register<VerifyObjectSourceBoundariesTask>("verifyObjectSourceBoundaries") {
    group = "verification"
    description = "Checks pure Java object types and guards the engine and facade source boundaries."
    repositoryDirectory.set(layout.projectDirectory)
}

val verifyApiJdeps = tasks.register<VerifyApiJdepsTask>("verifyApiJdeps") {
    group = "verification"
    description = "Proves the public Java API classes in the main JAR have no dependency outside java.base."
    jdepsExecutable.set(
        layout.file(providers.provider { File(System.getProperty("java.home"), "bin/jdeps") }),
    )
}
project(":engine").pluginManager.withPlugin("java") {
    verifyApiJdeps.configure {
        val mainJarTask = project(":engine").tasks.named<Jar>("jar")
        dependsOn(mainJarTask)
        apiJar.set(mainJarTask.flatMap(Jar::getArchiveFile))
    }
}

tasks.register("verifyK1Contract") {
    group = "verification"
    description = "Runs K1 regression and current object contract and source-boundary checks."
    dependsOn(
        ":engine:test",
        "verifyNoCliSurface",
        verifyObjectSourceBoundaries,
        verifyApiJdeps,
    )
}

val verifyApkEntryNameRules = tasks.register("verifyApkEntryNameRules") {
    group = "verification"
    description = "Tests the numbered-file rule on synthetic APK entries."
    doLast {
        val prefix = "META-INF/kernel-symbol-extractor/kernel-symbol-extractor/"
        val clean = listOf("LICENSE", "NOTICE", "build-identity.json", "version.2.json", "file 2a.txt",
            "folder 3/", "folder 3/child.txt", "release 2.0.json").map { prefix + it }
        val numbered = listOf("LICENSE 3", "NOTICE 3", "build-identity 3.json").map { prefix + it } +
            listOf("assets/part.name 12.bin", "classes.dex 10")
        VerifyAndroidApisTask.checkEntryNames("clean.apk", clean.asSequence().map(::ZipEntry))
        val failure = runCatching {
            val mixed = (clean + numbered.reversed()).asSequence().map(::ZipEntry)
            VerifyAndroidApisTask.checkEntryNames("mixed.apk", mixed)
        }.exceptionOrNull()
        check(failure is IllegalStateException &&
            failure.message == "Numbered files in mixed.apk:\n" + numbered.joinToString("\n")) {
            "Expected exactly the numbered APK paths in sorted order, got $failure"
        }
    }
}

tasks.withType<VerifyAndroidApisTask>().configureEach { dependsOn(verifyApkEntryNameRules) }

val verifyAndroidTestApis = tasks.register<VerifyAndroidApisTask>("verifyAndroidTestApis") {
    group = "verification"
    description = "Checks file names and direct KSE platform calls in the debug instrumentation APK."
}
fun registerAndroidSampleApiCheck(taskName: String, apkPath: String) =
    tasks.register<VerifyAndroidApisTask>(taskName) {
        group = "verification"
        description = "Checks file names and direct KSE platform calls in the isolated consumer APK under $apkPath."
        dependsOn("verifyIsolatedAndroidConsumer")
        apkDirectory.set(layout.projectDirectory.dir("samples/android-consumer/build/outputs/apk/$apkPath"))
    }

val verifyAndroidSampleApis = registerAndroidSampleApiCheck("verifyAndroidSampleApis", "debug")
val verifyAndroidSampleTestApis = registerAndroidSampleApiCheck("verifyAndroidSampleTestApis", "androidTest/debug")
val androidLibrary = project(":android")
androidLibrary.pluginManager.withPlugin("com.android.library") {
    val components = androidLibrary.extensions.getByType<LibraryAndroidComponentsExtension>()
    val sdk = components.sdkComponents
    components.onVariants(components.selector().withBuildType("debug")) { variant ->
        val dsl = androidLibrary.extensions.getByType<LibraryExtension>()
        val tool = "build-tools/${dsl.buildToolsVersion}/dexdump" +
            if (File.separatorChar == '\\') ".exe" else ""
        val versions = sdk.bootClasspath.map { paths ->
            paths.single { it.asFile.name == "android.jar" }.asFile.parentFile.resolve("data/api-versions.xml")
        }
        tasks.withType<VerifyAndroidApisTask>().configureEach {
            dexDump.set(sdk.sdkDirectory.map { it.file(tool) })
            apiVersions.fileProvider(versions)
        }
        val output = requireNotNull(variant.androidTest).artifacts.get(SingleArtifact.APK)
        verifyAndroidTestApis.configure { apkDirectory.set(output) }
    }
}

tasks.register("verifyK2Contract") {
    group = "verification"
    description = "Runs the blocking Java object and Android facade contract gates."
    dependsOn("verifyK1Contract", ":android:assembleRelease", ":android:assembleAndroidTest", verifyAndroidTestApis)
}

val verifyConsumerDefinitions = tasks.register<VerifyConsumerDefinitionsTask>("verifyConsumerDefinitions") {
    group = "verification"
    repositoryDirectory.set(layout.projectDirectory)
}

val isolatedJavaGradleHome =
    if (externalIsolatedJavaConsumerBuild) {
        File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-gradle-home")
    } else {
        repositoryBuildDirectory.dir("isolated-consumer-gradle-home/java").asFile
    }
val isolatedJavaProjectCache =
    File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-project-cache")
val isolatedJavaSampleBuildDirectory =
    File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-build")
val isolatedAndroidGradleHome = repositoryBuildDirectory.dir("isolated-consumer-gradle-home/android")
val cleanIsolatedJavaGradleHome = tasks.register<Delete>("cleanIsolatedJavaGradleHome") {
    delete(isolatedJavaGradleHome)
}
val cleanIsolatedAndroidGradleHome = tasks.register<Delete>("cleanIsolatedAndroidGradleHome") {
    delete(isolatedAndroidGradleHome)
}

val verifyIsolatedJavaConsumerPaths = tasks.register<VerifyExternalIsolatedJavaConsumerPathsTask>("verifyIsolatedJavaConsumerPaths") {
    group = "verification"
    description = "Checks fixed external Java consumer paths and the actual Gradle delete target before cleanup."
    approvedTargetPaths.set(
        listOf(
            isolatedJavaGradleHome.absolutePath,
            isolatedJavaProjectCache.absolutePath,
            isolatedJavaSampleBuildDirectory.absolutePath,
        ),
    )
    actualDeleteTargetPaths.set(
        cleanIsolatedJavaGradleHome.get().targetFiles.files.map { it.absolutePath },
    )
    enabled = externalIsolatedJavaConsumerBuild
}
if (externalIsolatedJavaConsumerBuild) {
    cleanIsolatedJavaGradleHome.configure {
        dependsOn(verifyIsolatedJavaConsumerPaths)
    }
}

fun Exec.configureIsolatedConsumer(sample: String, android: Boolean, vararg requestedTasks: String) {
    dependsOn(verifyPublicationMetadata, verifyConsumerDefinitions,
        if (android) cleanIsolatedAndroidGradleHome else cleanIsolatedJavaGradleHome)
    workingDir(layout.projectDirectory.dir("samples/$sample"))
    val isolatedOptions = if (android) {
        emptyList()
    } else if (externalIsolatedJavaConsumerBuild) {
        listOf(
            "--project-cache-dir",
            isolatedJavaProjectCache.absolutePath,
            "-Pkse.externalIsolatedJavaConsumerBuild=true",
        )
    } else {
        listOf("-Pkse.externalIsolatedJavaConsumerBuild=false")
    }
    commandLine(
        rootProject.file("gradlew").absolutePath,
        "--no-daemon",
        "--console=plain",
        "--no-configuration-cache",
        "--gradle-user-home",
        (if (android) isolatedAndroidGradleHome.asFile else isolatedJavaGradleHome).absolutePath,
        "-PstagedRepository=${stagingRepository.asFile.absolutePath}",
        "-PkseVersion=$versionValue",
        *isolatedOptions.toTypedArray(),
        *requestedTasks,
    )
}

val verifyIsolatedJavaConsumer = tasks.register<Exec>("verifyIsolatedJavaConsumer") {
    configureIsolatedConsumer("java-consumer", false, "clean", "verifyExternalProviderAnalyzerContract",
        "verifyJvmDecoderProvider", "verifyResolvedKseArtifacts")
}

val androidSdkPath =
    file("local.properties").takeIf(File::isFile)?.let { localProperties ->
        Properties().apply { localProperties.inputStream().use(::load) }.getProperty("sdk.dir")
    } ?: providers.environmentVariable("ANDROID_HOME").orNull

val verifyIsolatedAndroidConsumer = tasks.register<Exec>("verifyIsolatedAndroidConsumer") {
    configureIsolatedConsumer("android-consumer", true, "clean", "assembleDebug", "assembleDebugAndroidTest",
        "testDebugUnitTest", "verifyResolvedKseArtifacts")
    mustRunAfter(verifyIsolatedJavaConsumer)
    if (androidSdkPath != null) {
        environment("ANDROID_HOME", androidSdkPath)
        environment("ANDROID_SDK_ROOT", androidSdkPath)
    }
}

tasks.register("verifyIsolatedConsumers") {
    group = "verification"
    description = "Resolves Java API and Android consumers from a newly empty task-owned Gradle cache."
    dependsOn(verifyIsolatedJavaConsumer, verifyIsolatedAndroidConsumer, verifyAndroidSampleApis,
        verifyAndroidSampleTestApis)
}
