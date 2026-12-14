import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
    `maven-publish`
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
    withJavadocJar()
}

sourceSets {
    named("main") {
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/build-identity/kernel-symbol-extractor"))
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/legal-resources/kernel-symbol-extractor"))
    }
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.compilerArgs.add("-parameters")
}

tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgs.addAll(listOf("--add-modules", "jdk.jdi"))
}

val byteChunkAllocationAgentJar = tasks.register<Jar>("byteChunkAllocationAgentJar") {
    dependsOn(tasks.named("compileTestJava"))
    archiveFileName.set("byte-chunk-allocation-agent.jar")
    destinationDirectory.set(layout.buildDirectory.dir("test-agent"))
    from(sourceSets.named("test").map { it.output }) {
        include(
            "io/github/nickji2019/kernelsymbolextractor/ByteChunkAllocationAgent.class",
            "io/github/nickji2019/kernelsymbolextractor/ByteChunkAllocationAgent\$FailureState.class",
            "io/github/nickji2019/kernelsymbolextractor/ByteChunkAllocationAgent\$Transformer.class",
        )
    }
    manifest.attributes["Premain-Class"] =
        "io.github.nickji2019.kernelsymbolextractor.ByteChunkAllocationAgent"
}

tasks.withType<Javadoc>().configureEach {
    exclude("**/internal/bridge/**")
    classpath = sourceSets.main.get().compileClasspath + sourceSets.main.get().output
}

tasks.named<Jar>("sourcesJar") {
    from(sourceSets.main.get().allSource)
}

val mainSourcesJar = tasks.named<Jar>("sourcesJar")
val mainJavadocJar = tasks.named<Jar>("javadocJar")
tasks.named<Test>("test") {
    dependsOn(mainSourcesJar, mainJavadocJar)
    systemProperty(
        "kse.main.sources.jar",
        mainSourcesJar.get().archiveFile.get().asFile.absolutePath,
    )
    systemProperty(
        "kse.main.javadoc.jar",
        mainJavadocJar.get().archiveFile.get().asFile.absolutePath,
    )
}

tasks.named<ProcessResources>("processResources") {
    dependsOn(rootProject.tasks.named("generateBuildIdentity"), rootProject.tasks.named("prepareLegalResources"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--add-modules=jdk.jdi")
    dependsOn(byteChunkAllocationAgentJar)
    inputs.file(byteChunkAllocationAgentJar.flatMap { it.archiveFile })
    jvmArgs("-javaagent:${layout.buildDirectory.file("test-agent/byte-chunk-allocation-agent.jar").get().asFile.absolutePath}")
}

tasks.register<JavaExec>("profileF1DeviceTreeHeap") {
    group = "verification"
    description = "Runs one file-backed, non-retaining F1 heap-profile scan in a forked JVM."
    dependsOn(tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.DeviceTreeHeapProfileMain")
    maxHeapSize = "1g"
    providers.gradleProperty("f1Jfr").orNull?.let { jvmArgs("-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true") }
    val profileInput = providers.gradleProperty("f1Input")
    val profileKind = providers.gradleProperty("f1Kind")
    val profileCase = providers.gradleProperty("f1Case")
    val profileNodes = providers.gradleProperty("f1NodeTotal")
    val profileRatio = providers.gradleProperty("f1NodeRatio")
    val profileBarrier = providers.gradleProperty("f1Barrier")
    val profileRelease = providers.gradleProperty("f1Release")
    doFirst {
        val values = listOf(profileInput, profileKind, profileCase, profileNodes,
            profileRatio, profileBarrier, profileRelease).map { it.orNull }
        require(values.all { it != null }) {
            "Set -Pf1Input -Pf1Kind -Pf1Case -Pf1NodeTotal -Pf1NodeRatio -Pf1Barrier -Pf1Release"
        }
        val resolved = values.map { requireNotNull(it) }
        args("scan", resolved[1], resolved[0], resolved[2], resolved[3], resolved[4], resolved[5], resolved[6])
    }
}

tasks.register<JavaExec>("generateF1DeviceTreeHeapFixtures") {
    group = "verification"
    description = "Generates deterministic raw-FDT and vendor_boot heap-profile files outside the repository."
    dependsOn(tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.DeviceTreeHeapProfileMain")
    args("generate", providers.gradleProperty("f1FixtureDir").orElse("/tmp/kse-f1-heap").get())
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = "kernel-symbol-extractor"
            from(components["java"])
        }
    }
}
