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
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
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
        listOf("library", "capstone-android", "capstone-jvm", "cli", "jvm").forEach { obsolete ->
            check(!File(repository, obsolete).exists()) { "Obsolete module directory remains: $obsolete" }
            check(!settings.contains("\":$obsolete\"")) { "Obsolete module remains in settings: :$obsolete" }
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
        val expectedDependencies =
            linkedMapOf(
                "kernel-symbol-extractor" to emptyMap(),
                "kernel-symbol-extractor-engine" to mapOf("kernel-symbol-extractor" to version),
                "kernel-symbol-extractor-android" to
                    mapOf(
                        "kernel-symbol-extractor" to version,
                        "kernel-symbol-extractor-engine" to version,
                    ),
            )
        val primaryExtensions =
            mapOf(
                "kernel-symbol-extractor" to "jar",
                "kernel-symbol-extractor-engine" to "jar",
                "kernel-symbol-extractor-android" to "aar",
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

        val identities = linkedMapOf<String, ByteArray>()
        expectedDependencies.forEach { (artifactId, expectedInternalDependencies) ->
            val versionDirectory = File(groupDirectory, "$artifactId/$version")
            check(versionDirectory.isDirectory) { "Missing version directory for $artifactId:$version" }
            val files = versionDirectory.listFiles().orEmpty().filter(File::isFile)
            fun singlePayload(predicate: (File) -> Boolean, label: String): File {
                val matches = files.filter(predicate)
                check(matches.size == 1) { "$artifactId must have exactly one $label payload; found ${matches.map(File::getName)}" }
                return matches.single()
            }

            val pom = singlePayload({ it.name.endsWith(".pom") }, "POM")
            val moduleMetadata = singlePayload({ it.name.endsWith(".module") }, "Gradle Module Metadata")
            val sources = singlePayload({ it.name.endsWith("-sources.jar") }, "sources JAR")
            val javadoc = singlePayload({ it.name.endsWith("-javadoc.jar") }, "Javadoc JAR")
            val primaryExtension = primaryExtensions.getValue(artifactId)
            val primary =
                singlePayload(
                    {
                        it.name.endsWith(".$primaryExtension") &&
                            !it.name.endsWith("-sources.jar") &&
                            !it.name.endsWith("-javadoc.jar")
                    },
                    "primary artifact",
                )
            val conflictEntries = archiveEntryNames(primary).filter(conflictCopy::containsMatchIn)
            check(conflictEntries.isEmpty()) {
                "$artifactId primary artifact contains filesystem conflict copies: $conflictEntries"
            }
            val requiredPayloads = listOf(pom, moduleMetadata, sources, javadoc, primary)
            requiredPayloads.forEach { payload ->
                listOf("md5", "sha1").forEach { suffix ->
                    check(File(payload.parentFile, "${payload.name}.$suffix").isFile) {
                        "Missing Maven $suffix for ${payload.relativeTo(repository)}"
                    }
                }
            }
            if (signaturesRequired.get()) {
                requiredPayloads.forEach { payload ->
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
            if (artifactId == "kernel-symbol-extractor") {
                check(dependencyNodes.length == 0) { "The API POM must have zero dependencies." }
            }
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
            if (artifactId == "kernel-symbol-extractor") {
                check(allModuleDependencies.isEmpty()) { "The API module metadata must have zero dependencies." }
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
                "java-consumer" to "kernel-symbol-extractor",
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

    @TaskAction
    fun verify() {
        val repository = repositoryDirectory.get().asFile
        val apiRoot = File(repository, "api/src/main/java")
        val engineRoot = File(repository, "engine/src/main/kotlin")
        val engineJavaRoot = File(repository, "engine/src/main/java")
        val androidRoot = File(repository, "android/src/main")
        val apiSources = productionSources(apiRoot)
        val engineSources = productionSources(engineRoot) + productionSources(engineJavaRoot)
        val allSources = apiSources + engineSources

        check(apiSources.isNotEmpty()) { "API source set is empty." }
        check(engineSources.isNotEmpty()) { "Engine source set is empty." }
        val androidSources = productionSources(androidRoot)
        check(androidSources.map { it.name } == listOf(
            "AndroidBtfConversions.java", "AndroidBtfProvider.java",
            "AndroidKernelExtractors.java", "AndroidStaticDataProvider.java", "AndroidSymbolProvider.java",
            "AndroidDecoderFactory.java", "CapstoneAarch64Decoder.java")) {
            "Android production sources must match the approved provider surface."
        }
        listOf("commonMain", "commonTest", "androidMain", "jvmMain", "nativeMain").forEach { sourceSet ->
            check(repository.walkTopDown().none { it.isDirectory && it.name == sourceSet }) {
                "KMP source set is forbidden: $sourceSet"
            }
        }

        reject(allSources, repository, "CLI entry point", Regex("(?:fun\\s+main\\s*\\(|static\\s+void\\s+main\\s*\\()"))
        reject(
            apiSources,
            repository,
            "Persistence or platform type in the Java API",
            Regex(
                "(?:java\\.io\\.File|java\\.nio\\.file\\.Path|java\\.net\\.URI|ParcelFileDescriptor|" +
                    "Parcelable|Serializable|byte\\s*\\[\\]|ByteArray|kotlin\\.|android\\.|com\\.sun\\.jna|capstone)",
                RegexOption.IGNORE_CASE,
            ),
        )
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
        val unapprovedBridgeUsers = (apiSources + engineSources.filterNot {
            it.invariantSeparatorsPath.contains("/internal/bridge/") ||
                it.invariantSeparatorsPath.endsWith("/internal/code/CodeScanCoordinator.kt") ||
                it.invariantSeparatorsPath.endsWith("/KernelExtractors.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelAnalyzer.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelBtfConversions.java") ||
                it.invariantSeparatorsPath.endsWith("/KernelScan.java")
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
            .readText().contains("KernelScan.scanCodeInternal(")) {
            "Android code scan must enter the shared engine scan owner."
        }
        listOf("c", "cc", "cpp", "cxx", "h", "hpp").forEach { extension ->
            check(repository.walkTopDown().none { file ->
                file.isFile && file.extension == extension &&
                    file.invariantSeparatorsPath.contains("/src/main/") &&
                    file.relativeTo(repository).invariantSeparatorsPath != "android/src/main/cpp/decoder.cpp"
            }) { "Native production source is outside the approved Android JNI adapter." }
        }

        logger.lifecycle(
            "Verified source boundaries across ${apiSources.size} API and ${engineSources.size} engine files.",
        )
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
        val process =
            ProcessBuilder(
                jdepsExecutable.get().asFile.absolutePath,
                "--multi-release",
                "17",
                "--ignore-missing-deps",
                "--print-module-deps",
                jar.absolutePath,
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
            "The API JAR must depend only on java.base; jdeps targets were $targets:\n$output"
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
val signingRequired = releaseBuild || signingRehearsal
val useGpgSignatory = providers.environmentVariable("KSE_SIGNING_USE_GPG").orNull.equals("true", ignoreCase = true)
val releaseModuleArtifacts =
    linkedMapOf(
        "api" to "kernel-symbol-extractor",
        "engine" to "kernel-symbol-extractor-engine",
        "android" to "kernel-symbol-extractor-android",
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

val stagingRepository = layout.buildDirectory.dir("staging-deploy")
val generatedBuildIdentity = layout.buildDirectory.dir("generated/build-identity")
val generatedLegalResources = layout.buildDirectory.dir("generated/legal-resources")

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
    releaseMode.set(releaseBuild)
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
            url = stagingRepository.get().asFile.toURI()
        }
        publishing.publications.withType<MavenPublication>().configureEach {
            pom {
                name.set("Kernel Symbol Extractor ${project.name}")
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

        tasks.withType<PublishToMavenRepository>().configureEach {
            dependsOn(prepareStagingRepository)
        }
    }
}

val publishAllPublicationsToStagingRepository = tasks.register("publishAllPublicationsToStagingRepository") {
    group = "publishing"
    description = "Publishes the atomic release set to the clean local staging repository."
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
    if (signingRequired && useGpgSignatory) {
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
    description = "Proves the pure Java API JAR has no dependency outside java.base."
    jdepsExecutable.set(
        layout.file(providers.provider { File(System.getProperty("java.home"), "bin/jdeps") }),
    )
}
project(":api").pluginManager.withPlugin("java") {
    verifyApiJdeps.configure {
        val apiJarTask = project(":api").tasks.named<Jar>("jar")
        dependsOn(apiJarTask)
        apiJar.set(apiJarTask.flatMap(Jar::getArchiveFile))
    }
}

tasks.register("verifyK1Contract") {
    group = "verification"
    description = "Runs K1 regression and current object contract and source-boundary checks."
    dependsOn(
        ":api:test",
        ":api:javadoc",
        ":engine:test",
        "verifyNoCliSurface",
        verifyObjectSourceBoundaries,
        verifyApiJdeps,
    )
}

tasks.register("verifyK2Contract") {
    group = "verification"
    description = "Runs the blocking Java object and Android facade contract gates."
    dependsOn("verifyK1Contract", ":android:assembleRelease", ":android:assembleAndroidTest")
}

val verifyConsumerDefinitions = tasks.register<VerifyConsumerDefinitionsTask>("verifyConsumerDefinitions") {
    group = "verification"
    repositoryDirectory.set(layout.projectDirectory)
}

val isolatedJavaGradleHome = layout.buildDirectory.dir("isolated-consumer-gradle-home/java")
val isolatedAndroidGradleHome = layout.buildDirectory.dir("isolated-consumer-gradle-home/android")
val cleanIsolatedJavaGradleHome = tasks.register<Delete>("cleanIsolatedJavaGradleHome") {
    delete(isolatedJavaGradleHome)
}
val cleanIsolatedAndroidGradleHome = tasks.register<Delete>("cleanIsolatedAndroidGradleHome") {
    delete(isolatedAndroidGradleHome)
}

fun Exec.configureIsolatedConsumer(sample: String, android: Boolean, vararg requestedTasks: String) {
    dependsOn(verifyPublicationMetadata, verifyConsumerDefinitions,
        if (android) cleanIsolatedAndroidGradleHome else cleanIsolatedJavaGradleHome)
    workingDir(layout.projectDirectory.dir("samples/$sample"))
    commandLine(
        rootProject.file("gradlew").absolutePath,
        "--no-daemon",
        "--console=plain",
        "--no-configuration-cache",
        "--gradle-user-home",
        (if (android) isolatedAndroidGradleHome else isolatedJavaGradleHome).get().asFile.absolutePath,
        "-PstagedRepository=${stagingRepository.get().asFile.absolutePath}",
        "-PkseVersion=$versionValue",
        *requestedTasks,
    )
}

val verifyIsolatedJavaConsumer = tasks.register<Exec>("verifyIsolatedJavaConsumer") {
    configureIsolatedConsumer("java-consumer", false, "clean", "verifyExternalProviderAnalyzerContract",
        "verifyResolvedKseArtifacts")
}

val androidSdkPath =
    file("local.properties").takeIf(File::isFile)?.let { localProperties ->
        Properties().apply { localProperties.inputStream().use(::load) }.getProperty("sdk.dir")
    } ?: providers.environmentVariable("ANDROID_HOME").orNull

val verifyIsolatedAndroidConsumer = tasks.register<Exec>("verifyIsolatedAndroidConsumer") {
    configureIsolatedConsumer("android-consumer", true, "clean", "assembleDebug", "testDebugUnitTest",
        "verifyResolvedKseArtifacts")
    mustRunAfter(verifyIsolatedJavaConsumer)
    if (androidSdkPath != null) {
        environment("ANDROID_HOME", androidSdkPath)
        environment("ANDROID_SDK_ROOT", androidSdkPath)
    }
}

tasks.register("verifyIsolatedConsumers") {
    group = "verification"
    description = "Resolves Java API and Android consumers from a newly empty task-owned Gradle cache."
    dependsOn(verifyIsolatedJavaConsumer, verifyIsolatedAndroidConsumer)
}
