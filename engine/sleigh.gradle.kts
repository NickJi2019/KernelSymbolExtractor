import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.tasks.SourceSetContainer

// One build descriptor and one JNI source feed both JAR and AAR backends.
val descriptorFile = file("src/main/sleigh/backend.properties")
val descriptor = Properties().apply { descriptorFile.inputStream().use { load(it) } }
fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
val nativeSource = file("src/main/cpp/semantic.cpp")
val identity = digest((project.version.toString() + "\n" + descriptorFile.readText() + "\n" + digest(nativeSource.readBytes())).toByteArray())
val ghidraSource = file(providers.gradleProperty("kse.ghidraSource").orElse(System.getProperty("user.home") +
    "/.codex/builds/KernelSymbolExtractor/evidence/sleigh-feasibility-20261223/source/ghidra").get())
extra["sleighSource"] = ghidraSource
extra["sleighIdentity"] = identity
val output = layout.buildDirectory.dir("sleigh").get().asFile
val generatedResources = File(output, "resources")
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
val configure = tasks.register<Exec>("configureSleighNative") {
    dependsOn(provenance)
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine("/opt/homebrew/bin/cmake", "-S", file("src/main/cpp"), "-B", File(output,"host"),
        "-G", "Ninja", "-DCMAKE_BUILD_TYPE=Release", "-DGHIDRA_SOURCE=$ghidraSource", "-DKSE_BACKEND_IDENTITY=$identity")
}
val build = tasks.register<Exec>("buildSleighNative") {
    dependsOn(configure)
    commandLine("/opt/homebrew/bin/cmake", "--build", File(output,"host"), "--parallel", "2")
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
    commandLine(File(output,"host/sleigh_compiler"), File(output,"language/AARCH64.slaspec"), File(output,"language/AARCH64.sla"))
    doLast { check(digest(File(output,"language/AARCH64.sla").readBytes()) == languageDigest) { "SLEIGH language mismatch" } }
}
val bundleTask = tasks.register("bundleSleighBackend") {
    notCompatibleWithConfigurationCache("Stages the fixed local backend and its measured identity")
    dependsOn(language)
    doLast {
        check(System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") in listOf("aarch64", "arm64")) {
            "The current JVM backend build supports macOS arm64 only"
        }
        val binary = File(output,"host/libkse_sleigh.dylib")
        val sla = File(output,"language/AARCH64.sla")
        check(digest(sla.readBytes()) == languageDigest) { "SLEIGH language mismatch" }
        copy { from(binary); into(File(bundle,"macos-aarch64")) }
        copy { from(sla); into(bundle) }
        File(bundle,"backend.properties").writeText(descriptorFile.readText() +
            "identity=$identity\nkse.version=${project.version}\njni.sha256=${digest(nativeSource.readBytes())}\n" +
            "language.length=${sla.length()}\nnative.length=${binary.length()}\nnative.sha256=${digest(binary.readBytes())}\n")
    }
}
extensions.getByType<SourceSetContainer>().named("main") { resources.srcDir(generatedResources) }
tasks.named("processResources") { dependsOn(bundleTask) }
tasks.matching { it.name == "sourcesJar" }.configureEach {
    dependsOn(bundleTask)
    (this as Jar).from("src/main/cpp") { into("META-INF/kernel-symbol-extractor/sleigh/source") }
    from(descriptorFile) { into("META-INF/kernel-symbol-extractor/sleigh/source") }
}

val main = extensions.getByType<SourceSetContainer>().getByName("main")
val tests = extensions.getByType<SourceSetContainer>().getByName("test")
tasks.register<Test>("packagedSleighTest") {
    description = "Runs public Code extraction from the actual JAR, without main output directories."
    group = "verification"
    dependsOn(tasks.named("jar"), tasks.named("testClasses"))
    testClassesDirs = tests.output.classesDirs
    classpath = tests.output + files(tasks.named("jar")) + configurations.getByName("testRuntimeClasspath")
    include("**/PackagedSleighTest.class")
    useJUnitPlatform()
}
