import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.tasks.SourceSetContainer

// Explicit test oracle. No native artifact or service is included in main/publications.
val main = extensions.getByType<SourceSetContainer>().getByName("main")
val oracle = extensions.getByType<SourceSetContainer>().create("sleighDifferentialTest") {
    java.srcDir("src/sleighOracle/java")
    compileClasspath += main.output
}
configurations[oracle.implementationConfigurationName].extendsFrom(configurations.getByName("testImplementation"))
configurations[oracle.runtimeOnlyConfigurationName].extendsFrom(configurations.getByName("testRuntimeOnly"))
val sourceRoot = extra["sleighSource"] as File
val identity = extra["sleighIdentity"] as String
val output = layout.buildDirectory.dir("sleigh/oracle").get().asFile
val resources = layout.buildDirectory.dir("sleigh/oracle-resources").get().asFile
val configure = tasks.register<Exec>("configureSleighNativeOracle") {
    dependsOn("verifySleighProvenance")
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine("cmake", "-S", file("src/sleighOracle/cpp"), "-B", output, "-G", "Ninja",
        "-DCMAKE_BUILD_TYPE=Release", "-DGHIDRA_SOURCE=$sourceRoot", "-DKSE_BUILD_JNI_ORACLE=ON", "-DKSE_BACKEND_IDENTITY=$identity")
}
val build = tasks.register<Exec>("buildSleighNativeOracle") {
    dependsOn(configure)
    commandLine("cmake", "--build", output, "--target", "kse_sleigh", "--parallel", "2")
}
val bundle = tasks.register("bundleSleighNativeOracle") {
    dependsOn(build, "compileSleighLanguage")
    doLast {
        check(System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") in listOf("aarch64", "arm64")) {
            "The test-only native oracle currently supports macOS arm64"
        }
        fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val target = File(resources, "META-INF/kse-oracle/sleigh")
        val binary = File(output,"libkse_sleigh.dylib")
        val sla = layout.buildDirectory.file("sleigh/language/AARCH64.sla").get().asFile
        copy { from(binary); into(File(target,"macos-aarch64")) }
        copy { from(sla); into(target) }
        File(target,"backend.properties").writeText("identity=$identity\nwire.revision=3\n" +
            "language.sha256=${hash(sla)}\nlanguage.length=${sla.length()}\nnative.sha256=${hash(binary)}\nnative.length=${binary.length()}\n")
    }
}
tasks.register<Test>("javaSleighDifferentialTest") {
    group = "verification"
    description = "Compares the production Java backend with the isolated JNI oracle on existing PRIO/PID/TGID inputs."
    dependsOn(bundle, "sleighTestMainResources", tasks.named(oracle.classesTaskName))
    testClassesDirs = oracle.output.classesDirs
    classpath = oracle.output + main.output.classesDirs + files(resources, tasks.named("sleighTestMainResources")) +
        configurations[oracle.runtimeClasspathConfigurationName] + configurations.getByName("runtimeClasspath")
    javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    useJUnitPlatform()
}
