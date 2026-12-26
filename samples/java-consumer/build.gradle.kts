import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.Delete
import org.gradle.api.tasks.compile.JavaCompile
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

plugins {
    java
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
val approvedCheckout = File("/Users/nickji/Documents/Program/Project/KernelSymbolExtractor").canonicalFile
val approvedSampleDirectory = File(approvedCheckout, "samples/java-consumer").canonicalFile
val approvedGradleHome = File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-gradle-home")
val approvedProjectCache = File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-project-cache")
val approvedSampleBuild = File("/Users/nickji/.codex/builds/KernelSymbolExtractor/java-consumer-build")

if (externalIsolatedJavaConsumerBuild) {
    require(rootDir.canonicalFile == approvedSampleDirectory) {
        "External isolated Java consumer build opt-in is limited to the approved samples/java-consumer checkout."
    }
    layout.buildDirectory.set(approvedSampleBuild)
}

fun canonicalizedAfterExistingAncestor(path: Path): Path {
    val normalized = path.toAbsolutePath().normalize()
    var existing = normalized
    while (!Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
        existing = existing.parent ?: error("No existing ancestor for $normalized")
    }
    val realExisting = existing.toRealPath()
    return realExisting.resolve(existing.relativize(normalized)).normalize()
}

fun verifyNoSymlinksAndContainment(target: File, approved: File) {
    val targetPath = target.toPath().toAbsolutePath().normalize()
    val approvedPath = approved.toPath().toAbsolutePath().normalize()
    check(targetPath == approvedPath) { "Unexpected external Java consumer path: $targetPath != $approvedPath" }

    var cursor = targetPath.root ?: error("Path is not absolute: $targetPath")
    for (segment in targetPath) {
        cursor = cursor.resolve(segment)
        check(!Files.isSymbolicLink(cursor)) { "Symbolic-link path component is not allowed: $cursor" }
        if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS) && cursor != targetPath) {
            check(Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) {
                "Non-directory ancestor for external Java consumer path: $cursor"
            }
        }
    }
    check(canonicalizedAfterExistingAncestor(targetPath) == approvedPath) {
        "External Java consumer path resolves outside its approved location: $targetPath"
    }
    if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
        check(Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            "External Java consumer target must be absent or a directory: $targetPath"
        }
        val allowedTopLevelEntries = when (target.name) {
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

            else -> error("Unrecognized external Java consumer target: $targetPath")
        }
        val topLevelEntries = Files.list(targetPath).use { entries ->
            entries.map { it.fileName.toString() }.toList().sorted()
        }
        val unexpectedEntries = topLevelEntries.filterNot(allowedTopLevelEntries::contains)
        check(unexpectedEntries.isEmpty()) {
            "External Java consumer target contains entries outside the regenerable allowlist: " +
                    "$targetPath -> $unexpectedEntries"
        }
        Files.walk(targetPath).use { entries ->
            entries.forEach { entry ->
                check(!Files.isSymbolicLink(entry)) { "Nested symbolic link is not allowed: $entry" }
            }
        }
        logger.lifecycle("External Java consumer target inventory: $targetPath -> $topLevelEntries")
    }
}

val verifyExternalIsolatedJavaConsumerLayout = tasks.register("verifyExternalIsolatedJavaConsumerLayout") {
    group = "verification"
    description = "Checks fixed external Java consumer paths and the actual clean target before cleanup."
    onlyIf { externalIsolatedJavaConsumerBuild }
    doLast {
        check(gradle.gradleUserHomeDir.canonicalFile == approvedGradleHome.canonicalFile) {
            "Gradle user home is ${gradle.gradleUserHomeDir}, expected $approvedGradleHome"
        }
        check(gradle.startParameter.projectCacheDir?.canonicalFile == approvedProjectCache.canonicalFile) {
            "Project cache is ${gradle.startParameter.projectCacheDir}, expected $approvedProjectCache"
        }
        check(layout.buildDirectory.get().asFile.canonicalFile == approvedSampleBuild.canonicalFile) {
            "Sample build directory is ${layout.buildDirectory.get().asFile}, expected $approvedSampleBuild"
        }
        listOf(approvedGradleHome, approvedProjectCache, approvedSampleBuild).forEach { path ->
            verifyNoSymlinksAndContainment(path, path)
        }
        val rawDeleteTargets = tasks.named<Delete>("clean").get().targetFiles.files
            .map { it.toPath().toAbsolutePath().normalize() }
        val expectedDeleteTarget = approvedSampleBuild.toPath().toAbsolutePath().normalize()
        check(rawDeleteTargets.size == 1 && rawDeleteTargets.single() == expectedDeleteTarget) {
            "clean raw targets $rawDeleteTargets do not exactly match $expectedDeleteTarget"
        }
        val canonicalDeleteTargets = rawDeleteTargets.map(::canonicalizedAfterExistingAncestor)
        val expectedCanonicalTarget = canonicalizedAfterExistingAncestor(expectedDeleteTarget)
        check(canonicalDeleteTargets == listOf(expectedCanonicalTarget)) {
            "clean canonical targets $canonicalDeleteTargets do not exactly match $expectedCanonicalTarget"
        }
        logger.lifecycle("External Java consumer child path preflight passed; cleanTargets=$canonicalDeleteTargets")
    }
}
if (externalIsolatedJavaConsumerBuild) {
    tasks.named<Delete>("clean").configure {
        dependsOn(verifyExternalIsolatedJavaConsumerLayout)
    }
}

val kseVersion = providers.gradleProperty("kseVersion").get()

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("io.github.nickji2019:kernel-symbol-extractor:$kseVersion")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.register("verifyResolvedKseArtifacts") {
    group = "verification"
    notCompatibleWithConfigurationCache("Compares resolved binaries with this staging manifest")
    doLast {
        val actual =
            configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "io.github.nickji2019" }
                .associate { it.module to it.version }
        val expected = mapOf(
            "kernel-symbol-extractor" to kseVersion,
        )
        check(actual == expected) { "Resolved KSE artifacts are $actual, expected $expected" }
        val runtime = configurations.runtimeClasspath.get()
        val rootId = runtime.incoming.resolutionResult.rootComponent.get().id
        check(runtime.incoming.resolutionResult.allComponents.none { it.id is ProjectComponentIdentifier && it.id != rootId }) {
            "Project substitutions are not permitted in this consumer"
        }
        val manifest = Properties().apply {
            file(providers.gradleProperty("stagedRepository").get()).resolve("current-build.properties").inputStream().use { load(it) }
        }
        val artifact = runtime.resolvedConfiguration.resolvedArtifacts.single { it.moduleVersion.id.group == "io.github.nickji2019" }
        val id = artifact.moduleVersion.id
        check(manifest.getProperty("${id.name}.gav") == "${id.group}:${id.name}:${id.version}")
        val digest = MessageDigest.getInstance("SHA-256").digest(artifact.file.readBytes()).joinToString("") { "%02x".format(it) }
        check(manifest.getProperty("${id.name}.sha256") == digest) { "Resolved artifact differs from this build" }
    }
}

tasks.register("printTestRuntimeClasspath") {
    group = "verification"
    description = "Prints the test runtime classpath for direct process measurements."
    dependsOn(tasks.named("testClasses"))
    doLast {
        println(sourceSets["test"].runtimeClasspath.asPath)
    }
}

tasks.register<JavaExec>("verifyExternalProviderAnalyzerContract") {
    group = "verification"
    description = "Exercises declared and undeclared external provider results through the analyzer."
    dependsOn(tasks.named("classes"))
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.sample.JavaConsumerSmoke")
}


