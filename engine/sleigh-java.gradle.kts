import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.Properties
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("com.gradleup.shadow:shadow-gradle-plugin:9.4.3") }
}

val engine = project
val work = layout.buildDirectory.dir("sleigh-java").get().asFile
val descriptor = extra["sleighDescriptor"] as Properties
val distribution = File(work, descriptor.getProperty("ghidra.distribution"))
val archive = File(work, descriptor.getProperty("ghidra.archive"))
val expected = descriptor.getProperty("ghidra.archive.sha256")
val jars = fileTree(File(distribution, "Ghidra/Framework")) { include("**/lib/*.jar") }
val toolchains = extensions.getByType<JavaToolchainService>()
val java17 = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }
val java25 = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
val java17Home get() = java17.get().metadata.installationPath.asFile
val upstreamSource = extra["sleighSource"] as File
val r8Jar = File(System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: error("Android SDK required to build the Java SLEIGH runtime"), "build-tools/37.0.0/lib/d8.jar")
val prepare = engine.tasks.register("prepareJavaSleighBuildInputs") {
    notCompatibleWithConfigurationCache("Pinned third-party build input")
    doLast {
        check(MessageDigest.getInstance("SHA-256").digest(r8Jar.readBytes()).joinToString("") { "%02x".format(it) } == descriptor.getProperty("r8.sha256")) { "R8 build tool identity mismatch" }
        work.mkdirs()
        if (!archive.exists()) {
            URI("https://github.com/NationalSecurityAgency/ghidra/releases/download/${descriptor.getProperty("ghidra.tag")}/${archive.name}")
                .toURL().openStream().use { input -> archive.outputStream().use { input.copyTo(it) } }
        }
        val hash = MessageDigest.getInstance("SHA-256")
        archive.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                hash.update(buffer, 0, size)
            }
        }
        check(hash.digest().joinToString("") { "%02x".format(it) } == expected) { "Ghidra release digest mismatch" }
        if (!distribution.exists()) {
            engine.copy { from(engine.zipTree(archive)); into(work) }
        }
        ZipFile(archive).use { zip ->
            val inputs = zip.entries().asSequence().filter { !it.isDirectory &&
                (it.name.contains("/Ghidra/Framework/") && it.name.endsWith(".jar") ||
                    it.name.contains("/Ghidra/Processors/AARCH64/data/languages/")) }.toList()
            for (entry in inputs) {
                val target = File(work, entry.name)
                val original = zip.getInputStream(entry).use { it.readBytes() }
                check(target.readBytes().contentEquals(original)) { "Expanded Ghidra build input changed: ${target.name}" }
            }
            check(jars.files.map { it.relativeTo(work).invariantSeparatorsPath }.toSet() ==
                inputs.filter { it.name.endsWith(".jar") }.map { it.name }.toSet()) { "Unexpected build JAR" }
        }
    }
}
val generatedLanguage = File(work, "generated/ghidra/app/plugin/processors/sleigh/SleighLanguage.java")
val generateMemory = engine.tasks.register("generateJavaSleighMemoryInput") {
    dependsOn(prepare, "verifySleighProvenance")
    doLast {
        val upstream = upstreamSource
        var source = File(upstream, "Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighLanguage.java").readText()
        val constructor = "\tSleighLanguage(SleighLanguageDescription description) throws SleighException {"
        check(source.split(constructor).size == 2)
        source = source.replace(constructor, engine.file("src/sleighRuntime/adaptations/SleighLanguage.constructor.java.inc").readText().replace("@KSE_LANGUAGE_SHA256@", descriptor.getProperty("language.sha256")) + "\n" + constructor)
        val parse = "\t\tif (alignment != 1) {"
        check(source.split(parse).size == 2)
        source = source.replace(parse, "\t\tinstructProtoMap.clear(); // No prototypes retained across windows\n" + parse)
        generatedLanguage.parentFile.mkdirs()
        generatedLanguage.writeText(source)
    }
}
val closureClasses = File(work, "closure-classes")
val runtimeGenerated = File(work, "runtime-generated")
val runtimeAdaptations = setOf("ghidra/app/plugin/processors/sleigh/SleighLanguage.java",
    "ghidra/app/plugin/processors/sleigh/SleighInstructionPrototype.java",
    "ghidra/app/plugin/processors/sleigh/SleighParserContext.java",
    "ghidra/app/plugin/processors/sleigh/PcodeEmitObjects.java",
    "ghidra/program/model/lang/RegisterBuilder.java", "generic/stl/Pair.java")
val generateRuntime = engine.tasks.register("generateJavaSleighRuntimeInputs") {
    dependsOn(generateMemory)
    doLast {
        val upstream = File(upstreamSource, "Ghidra/Framework/SoftwareModeling/src/main/java")
        val fault = "io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.RuntimeFault"
        fun String.once(before: String, after: String): String {
            check(split(before).size == 2) { "Runtime adaptation anchor not unique: $before" }
            return replace(before, after)
        }
        for (relative in runtimeAdaptations) {
            var text = when {
                relative.endsWith("/SleighLanguage.java") -> generatedLanguage.readText()
                relative == "generic/stl/Pair.java" -> File(upstreamSource, "Ghidra/Framework/Generic/src/main/java/$relative").readText()
                else -> File(upstream, relative).readText()
            }
            text = when {
                relative.endsWith("/SleighLanguage.java") -> text.once("throw new UnknownInstructionException();", "throw $fault.preserve(e);")
                relative.endsWith("/SleighInstructionPrototype.java") -> {
                    val start = text.indexOf("public PcodeOp[] getPcode(InstructionContext context, PcodeOverride override)")
                    val end = text.indexOf("public void getPcodePacked", start)
                    check(start > 0 && end > start)
                    val method = text.substring(start, end).once(
                        "Msg.error(this, \"Pcode error at \" + context.getAddress() + \": \" + e.getMessage());",
                        "throw $fault.preserve(e);")
                    text.substring(0, start) + method + text.substring(end)
                }
                relative.endsWith("/SleighParserContext.java") -> {
                    val start = text.indexOf("\t\t\tMsg.error(this, \"Could not compute inst_next2: \" + e);")
                    val end = text.indexOf("return Address.NO_ADDRESS;", start) + "return Address.NO_ADDRESS;".length
                    check(start > 0 && end > start)
                    text.substring(0, start) + "\t\t\tthrow $fault.preserve(e);" + text.substring(end)
                }
                relative.endsWith("/RegisterBuilder.java") -> text.once(
                    "Msg.error(this, \"Duplicate register name: \" + name);",
                    "throw new $fault($fault.Code.TRANSLATE);")
                relative == "generic/stl/Pair.java" -> text
                    .once("SystemUtilities.isEqual(first, other.first)", "java.util.Objects.equals(first, other.first)")
                    .once("SystemUtilities.isEqual(second, other.second)", "java.util.Objects.equals(second, other.second)")
                else -> text.once("\t\tint updatedOpcode = checkOverrides(opcode, in);",
                    "\t\t$fault.beforeEmit(oplist.size());\n\t\tint updatedOpcode = checkOverrides(opcode, in);")
            }
            File(runtimeGenerated, relative).apply { parentFile.mkdirs(); writeText(text) }
        }
    }
}
val closureAnnotations = engine.configurations.detachedConfiguration(*listOf(
    "com.google.code.findbugs:jsr305:3.0.2", "org.checkerframework:checker-qual:3.37.0",
    "com.google.errorprone:error_prone_annotations:2.21.1", "com.google.j2objc:j2objc-annotations:2.8"
).map { engine.dependencies.create(it) }.toTypedArray()).apply { isTransitive = false }
val compileClosure = engine.tasks.register<JavaCompile>("compileJavaSleighClosure") {
    dependsOn(generateRuntime)
    javaCompiler.set(toolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    source(engine.fileTree(runtimeGenerated) { include("**/*.java") }, engine.fileTree("src/sleighRuntime/java") {
        include("**/RawSleighRuntime.java", "**/RuntimeFault.java", "**/LanguageIdentityException.java")
    })
    classpath = jars // Exploration compiler references only; never a final runtime classpath.
    destinationDirectory.set(closureClasses)
    options.release.set(17)
    source(engine.provider {
        val sourceRoot = upstreamSource
        engine.file("src/sleighRuntime/upstream-sources.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith('#') }
            .filter { it.substringAfter("/src/main/java/") !in runtimeAdaptations }
            .map { File(sourceRoot, "Ghidra/Framework/$it").also { source -> check(source.isFile) } }
    })
    doFirst { logger.lifecycle("Compiling {} source files for Java 17", source.files.size) }
}
val closureInput = engine.tasks.register<Jar>("packageJavaSleighClosureInput") {
    dependsOn(compileClosure)
    archiveFileName.set("closure-input.jar")
    destinationDirectory.set(work)
    from(closureClasses)
}
engine.tasks.register<JavaExec>("exploreJavaSleighClosure") {
    dependsOn(closureInput)
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    classpath = engine.files(r8Jar)
    mainClass.set("com.android.tools.r8.R8")
    doFirst {
        args = listOf("--classfile", "--no-data-resources", "--output", File(work, "closure.jar").absolutePath,
            "--pg-conf", engine.file("src/sleighRuntime/runtime-keep.pro").absolutePath,
            "--lib", java25.get().metadata.installationPath.asFile.absolutePath,
            closureInput.get().archiveFile.get().asFile.absolutePath,
            jars.files.single { it.name == "guava-32.1.3-jre.jar" }.absolutePath) + closureAnnotations.files.map { it.absolutePath } +
            jars.files.filter { it.name != "guava-32.1.3-jre.jar" }.flatMap { listOf("--classpath", it.absolutePath) }
    }
}
engine.tasks.register<JavaExec>("shrinkJavaSleighRuntime") {
    dependsOn("exploreJavaSleighClosure")
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    classpath = engine.files(r8Jar)
    mainClass.set("com.android.tools.r8.R8")
    doFirst {
        args = listOf("--classfile", "--no-data-resources", "--output", File(work, "runtime.jar").absolutePath,
            "--pg-conf", engine.file("src/sleighRuntime/runtime-keep.pro").absolutePath,
            "--lib", java17Home.absolutePath, File(work, "closure.jar").absolutePath)
    }
}

val provenance = tasks.register("stageJavaSleighProvenance") {
    dependsOn(compileClosure)
    doLast {
        fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val selected = file("src/sleighRuntime/upstream-sources.txt").readLines().filter { it.isNotBlank() && !it.startsWith('#') }
        val entries = selected.map { "${hash(File(upstreamSource,"Ghidra/Framework/$it"))}  upstream/$it" } +
            fileTree("src/sleighRuntime").files.sortedBy { it.path }.map { "${hash(it)}  kse/${it.relativeTo(file("src/sleighRuntime")).invariantSeparatorsPath}" } +
            fileTree(runtimeGenerated).files.sortedBy { it.path }.map { "${hash(it)}  adapted/${it.relativeTo(runtimeGenerated).invariantSeparatorsPath}" }
        File(work,"runtime-provenance.txt").writeText("ghidra.revision=${descriptor.getProperty("ghidra.revision")}\n" +
            "distribution.sha256=$expected\nr8.sha256=${hash(r8Jar)}\nshadow.version=9.4.3\n" + entries.joinToString("\n",postfix="\n"))
    }
}
val runtime = tasks.register<ShadowJar>("packageJavaSleighRuntime") {
    dependsOn("shrinkJavaSleighRuntime", provenance)
    archiveFileName.set("sleigh-java-runtime.jar")
    destinationDirectory.set(work)
    configurations = emptyList()
    from(zipTree(File(work, "runtime.jar")))
    for (prefix in listOf("ghidra", "generic", "com.google")) {
        relocate(prefix, "io.github.nickji2019.kernelsymbolextractor.internal.sleigh.shaded.$prefix")
    }
    from(upstreamSource) {
        include("LICENSE", "NOTICE", "licenses/Apache_License_2.0.txt")
        into("META-INF/kernel-symbol-extractor/sleigh/legal/ghidra")
    }
    from(zipTree(File(distribution,"Ghidra/Framework/Generic/lib/guava-32.1.3-jre.jar"))) {
        include("META-INF/LICENSE"); into("META-INF/kernel-symbol-extractor/sleigh/legal/guava")
    }
    from("src/sleighRuntime/upstream-sources.txt") { into("META-INF/kernel-symbol-extractor/sleigh/legal/ghidra") }
    from(files(File(work,"runtime-provenance.txt"),file("src/sleighRuntime/README.md"))) { into("META-INF/kernel-symbol-extractor/sleigh/legal") }
}
val verifyRuntime = tasks.register("verifyJavaSleighRuntime") {
    dependsOn(runtime)
    doLast {
        val file = runtime.get().archiveFile.get().asFile
        val forbidden = listOf("ghidra/", "generic/", "com/google/", "java/awt/", "javax/swing/")
        val names = ZipFile(file).use { zip ->
            zip.entries().asSequence().filter { it.name.endsWith(".class") }.map {
                check(forbidden.none(it.name::startsWith)) { "Unrelocated type ${it.name}" }
                check(listOf("/ghidra/framework/", "/ghidra/pcodeCPort/", "/ghidra/util/Msg", "/ghidra/util/SystemUtilities").none(it.name::contains)) { "Host type ${it.name}" }
                zip.getInputStream(it).use { bytes -> java.io.DataInputStream(bytes).use { data ->
                    check(data.readInt() == 0xCAFEBABE.toInt()); data.readUnsignedShort()
                    check(data.readUnsignedShort() <= 61) { "Not Java17: ${it.name}" }
                } }
                it.name.removeSuffix(".class").replace('/', '.')
            }.toList()
        }
        val missing = providers.exec { commandLine(File(java17Home,"bin/jdeps"), "--missing-deps", file) }.standardOutput.asText.get()
        check(missing.isBlank()) { "Unresolved runtime dependencies: $missing" }
        val methods = providers.exec { commandLine(listOf(File(java17Home,"bin/javap").absolutePath,"-p","-classpath",file.absolutePath)+names) }.standardOutput.asText.get()
        check(!Regex("\\bnative\\b").containsMatchIn(methods)) { "Native method retained" }
        logger.lifecycle("Java runtime verified: {} relocated classes, {} bytes, major<=61, missing=0, native=0",names.size,file.length())
    }
}
dependencies.add("compileOnly", files(runtime))
// Production variants carry only the embedded classes, not a second file dependency.
dependencies.add("testRuntimeOnly", files(runtime))
tasks.named<Jar>("jar") {
    dependsOn(verifyRuntime)
    from(provider { zipTree(runtime.get().archiveFile.get().asFile) }) { exclude("META-INF/MANIFEST.MF") }
}
tasks.matching { it.name == "sourcesJar" }.configureEach {
    this as Jar
    dependsOn("generateJavaSleighRuntimeInputs")
    from("src/sleighRuntime") { into("META-INF/kernel-symbol-extractor/sleigh/source/kse") }
    from(runtimeGenerated) { into("META-INF/kernel-symbol-extractor/sleigh/source/adapted") }
    from(File(upstreamSource,"Ghidra/Framework")) {
        include(file("src/sleighRuntime/upstream-sources.txt").readLines().filter { it.isNotBlank() && !it.startsWith('#') })
        into("META-INF/kernel-symbol-extractor/sleigh/source/upstream")
    }
    from(file("sleigh-java.gradle.kts")) { into("META-INF/kernel-symbol-extractor/sleigh/source") }
}
