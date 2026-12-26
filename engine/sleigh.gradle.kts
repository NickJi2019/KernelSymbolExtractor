import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.tasks.SourceSetContainer

// Fixed source and SLA identity shared by JVM and Android Java runtimes.
val descriptorFile = file("src/main/sleigh/backend.properties")
val descriptor = Properties().apply { descriptorFile.inputStream().use { load(it) } }
fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
val nativeSource = file("src/sleighOracle/cpp/semantic.cpp")
val identity = digest((project.version.toString() + "\n" + descriptorFile.readText()).toByteArray())
val explicitSource = providers.gradleProperty("kse.ghidraSource").orNull
val ghidraSource = explicitSource?.let { file(it) } ?: layout.buildDirectory.dir("ghidra-source").get().asFile
extra["sleighSource"] = ghidraSource
extra["sleighDescriptor"] = descriptor
extra["sleighIdentity"] = identity
val output = layout.buildDirectory.dir("sleigh").get().asFile
val generatedResources = File(output, "java-resources")
val bundle = File(generatedResources, "META-INF/kernel-symbol-extractor/sleigh")
val legal = File(bundle, "legal")
val cpp = "Ghidra/Features/Decompiler/src/decompile/cpp"
val languages = "Ghidra/Processors/AARCH64/data/languages"
val revision = descriptor.getProperty("ghidra.revision")
val languageDigest = descriptor.getProperty("language.sha256")
fun git(vararg args: String): String = providers.exec {
    workingDir(ghidraSource)
    commandLine(listOf("git") + args)
}.standardOutput.asText.get().trim()

// Deliberate network operation: ordinary builds only validate the supplied source.
tasks.register("prepareSleighSource") {
    group = "build setup"
    notCompatibleWithConfigurationCache("Prepares and verifies a pinned external source checkout")
    doLast {
        if (!ghidraSource.exists()) {
            check(explicitSource == null) { "Explicit Ghidra source must already exist" }
            ghidraSource.parentFile.mkdirs()
            providers.exec {
                commandLine("git", "clone", "--depth", "1", "--branch", descriptor.getProperty("ghidra.tag"),
                    "https://github.com/NationalSecurityAgency/ghidra.git", ghidraSource.absolutePath)
            }.result.get().assertNormalExitValue()
        }
        check(git("rev-parse", "HEAD") == revision) { "Ghidra revision mismatch" }
        check(git("status", "--porcelain", "--untracked-files=all").isEmpty()) { "Ghidra input is not clean" }
    }
}

val provenance = tasks.register("verifySleighProvenance") {
    notCompatibleWithConfigurationCache("Checks fixed external source identity at execution time")
    doLast {
        check(git("rev-parse", "HEAD") == revision) { "Ghidra revision mismatch" }
        check(git("status", "--porcelain", "--untracked-files=all").isEmpty()) { "Ghidra input is not clean" }
        val paths = git("ls-files", cpp, languages, "LICENSE", "NOTICE", "licenses",
            "Ghidra/Features/Decompiler/certification.manifest", "Ghidra/Features/Decompiler/Module.manifest",
            "Ghidra/Processors/AARCH64/certification.manifest").lines().filter { it.isNotBlank() }.sorted()
        legal.mkdirs()
        File(legal, "provenance.txt").writeText("revision=$revision\n" + paths.joinToString("\n", postfix="\n") {
            "${digest(File(ghidraSource,it).readBytes())}  $it"
        })
        copy {
            from(ghidraSource) {
                include("LICENSE", "NOTICE", "licenses/Apache_License_2.0.txt", "licenses/zlib_License.txt",
                    "Ghidra/Features/Decompiler/certification.manifest", "Ghidra/Features/Decompiler/Module.manifest",
                    "Ghidra/Processors/AARCH64/certification.manifest")
            }
            into(legal)
        }
        listOf("slghparse.cc", "pcodeparse.cc", "slghscan.cc").forEach {
            File(legal,"$it.header.txt").writeText(File(ghidraSource,"$cpp/$it").readLines().take(100).joinToString("\n"))
        }
    }
}
val configure = tasks.register<Exec>("configureSleighCompiler") {
    dependsOn(provenance)
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine("cmake", "-S", file("src/sleighOracle/cpp"), "-B", File(output,"compiler"),
        "-G", "Ninja", "-DCMAKE_BUILD_TYPE=Release", "-DGHIDRA_SOURCE=$ghidraSource", "-DKSE_BUILD_JNI_ORACLE=OFF")
}
val build = tasks.register<Exec>("buildSleighCompiler") {
    dependsOn(configure)
    commandLine("cmake", "--build", File(output,"compiler"), "--target", "sleigh_compiler", "--parallel", "2")
}
val stage = tasks.register<Copy>("stageSleighLanguage") {
    dependsOn(provenance)
    from(File(ghidraSource,languages)) { include("*.sinc", "*.slaspec") }
    into(File(output,"language"))
}
val language = tasks.register<Exec>("compileSleighLanguage") {
    notCompatibleWithConfigurationCache("Verifies generated language against the pinned descriptor")
    dependsOn(build,stage)
    inputs.files(fileTree(File(output,"language")) { include("*.sinc", "*.slaspec") })
    outputs.file(File(output,"language/AARCH64.sla"))
    commandLine(File(output,"compiler/sleigh_compiler"), File(output,"language/AARCH64.slaspec"), File(output,"language/AARCH64.sla"))
    doLast { check(digest(File(output,"language/AARCH64.sla").readBytes()) == languageDigest) { "SLEIGH language mismatch" } }
}
val bundleTask = tasks.register("bundleSleighBackend") {
    notCompatibleWithConfigurationCache("Stages the fixed local backend and its measured identity")
    dependsOn(language, "verifyJavaSleighRuntime")
    doLast {
        val sla = File(output,"language/AARCH64.sla")
        check(digest(sla.readBytes()) == languageDigest) { "SLEIGH language mismatch" }
        copy { from(sla); into(bundle) }
        val runtime = layout.buildDirectory.file("sleigh-java/sleigh-java-runtime.jar").get().asFile
        File(bundle,"backend.properties").writeText(descriptorFile.readText() +
            "identity=$identity\nkse.version=${project.version}\nlanguage.length=${sla.length()}\nruntime.sha256=${digest(runtime.readBytes())}\n")
    }
}
extensions.getByType<SourceSetContainer>().named("main") { resources.srcDir(generatedResources) }
tasks.named("processResources") { dependsOn(bundleTask) }
tasks.matching { it.name == "sourcesJar" }.configureEach {
    dependsOn(bundleTask)
    this as Jar
    from(descriptorFile) { into("META-INF/kernel-symbol-extractor/sleigh/source") }
}

val main = extensions.getByType<SourceSetContainer>().getByName("main")
val tests = extensions.getByType<SourceSetContainer>().getByName("test")
tasks.register<Test>("packagedSleighTest") {
    description = "Runs public Code extraction from the actual JAR, without main output directories."
    group = "verification"
    dependsOn(tasks.named("jar"), tasks.named("testClasses"))
    testClassesDirs = tests.output.classesDirs
    classpath = tests.output + files(tasks.named("jar")) + configurations.getByName("testRuntimeClasspath").filter { it.name != "sleigh-java-runtime.jar" }
    include("**/PackagedSleighTest.class")
    javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    useJUnitPlatform()
}
