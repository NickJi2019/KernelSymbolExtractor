import java.nio.file.Files

/* Builds the JVM library and packages the Java decoder with its language resources. */

plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.kotlin.jvm)
    signing
}


kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
    withJavadocJar()
}

sourceSets.main { java.srcDir("src/sleigh/java") }
sourceSets.test { java.srcDir(rootProject.file("samples/code-rules/java")) }

// Run the async example against this checkout and the bundled inputs.
val asyncExample = sourceSets.create("asyncExample") {
    java.srcDirs(rootProject.file("samples/first-symbol/async/java"), rootProject.file("samples/first-symbol/common"))
    java.include("example/AsyncLookup.java", "example/FirstSymbol.java")
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

tasks.register<JavaExec>("runAsyncExample") {
    group = "application"
    description = "Look up a symbol and a BTF type using the bundled inputs."
    classpath = asyncExample.runtimeClasspath
    mainClass.set("example.AsyncLookup")
    workingDir(rootProject.file("samples/first-symbol/shared"))
}

// Explicit diagnostic run only: no profiler flags or classes enter production artifacts.
tasks.register<JavaExec>("profileBtf") {
    group = "verification"
    description = "Profile the prepared BTF caller with JFR, stage memory snapshots and NMT."
    dependsOn(tasks.testClasses, tasks.jar)
    classpath = files(sourceSets.test.get().output, tasks.named<Jar>("jar").flatMap { it.archiveFile }) +
        configurations.testRuntimeClasspath.get()
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.BtfProfileMain")
    providers.gradleProperty("kse.btfProfileJava").orNull?.let { setExecutable(it) }
    jvmArgs("-XX:NativeMemoryTracking=summary")
    doFirst {
        val input = providers.gradleProperty("kse.btfProfileInput").orNull
            ?: error("Set -Pkse.btfProfileInput to the local image")
        val output = providers.gradleProperty("kse.btfProfileOutput").orNull
            ?: error("Set -Pkse.btfProfileOutput to a new persistent evidence directory")
        val mode = providers.gradleProperty("kse.btfProfileMode").getOrElse("extract")
        require(mode == "extract" || mode == "scan") { "Profile mode must be extract or scan" }
        val scratch = file(output).resolve("scratch")
        Files.createDirectories(scratch.toPath())
        systemProperty("java.io.tmpdir", scratch.absolutePath)
        args(mode, input, file(output).absolutePath)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.compilerArgs.add("-parameters")
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Javadoc>().configureEach {
    exclude("**/internal/**")
}

tasks.withType<Jar>().configureEach {
    from(rootProject.files("LICENSE", "NOTICE")) { into("META-INF") }
}

// Only the test JVM injects allocation failures into byte snapshots.
val allocationAgent = tasks.register<Jar>("byteBufferAllocationAgentJar") {
    archiveFileName.set("byte-buffer-allocation-agent.jar")
    destinationDirectory.set(layout.buildDirectory.dir("test-agent"))
    from(sourceSets.test.get().output) {
        include("io/github/nickji2019/kernelsymbolextractor/ByteBufferAllocationAgent*.class")
    }
    manifest.attributes["Premain-Class"] = "io.github.nickji2019.kernelsymbolextractor.ByteBufferAllocationAgent"
}

tasks.test {
    useJUnitPlatform()
    exclude("**/PackagedSleighTest.class")
    val agent = allocationAgent.get().archiveFile.get().asFile
    dependsOn(allocationAgent)
    inputs.file(agent)
    jvmArgs("--add-modules=jdk.jdi", "-javaagent:${agent.absolutePath}")
    systemProperty("kse.test.version", project.version.toString())
    for (kind in listOf("sources", "javadoc")) {
        val archive = tasks.named<Jar>("${kind}Jar")
        dependsOn(archive)
        inputs.file(archive.flatMap { it.archiveFile })
        systemProperty("kse.main.$kind.jar", archive.get().archiveFile.get().asFile.absolutePath)
    }
}

tasks.processResources {
    val identity = mapOf("groupId" to project.group.toString(), "version" to project.version.toString())
    inputs.properties(identity)
    filesMatching("META-INF/kernel-symbol-extractor/kernel-symbol-extractor/build-identity.json") {
        expand(identity)
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = "kernel-symbol-extractor"
            from(components["java"])
            pom {
                name.set("Kernel Symbol Extractor")
                description.set(
                    "Provides Java object APIs for extracting kernel type, symbol, initialized object, " +
                            "device-tree, and physical-layout evidence from kernel artifacts and metadata.",
                )
                url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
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
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/NickJi2019/KernelSymbolExtractor.git")
                    developerConnection.set("scm:git:ssh://git@github.com:NickJi2019/KernelSymbolExtractor.git")
                    url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
                    tag.set("HEAD")
                }
            }
        }
    }
}

apply(from = rootProject.file("release-signing.gradle.kts"))

val sleighTest = sourceSets.create("sleighTest") {
    java.srcDir(rootProject.file("samples/code-rules/java"))
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output + sourceSets.main.get().runtimeClasspath
}
configurations[sleighTest.implementationConfigurationName].extendsFrom(configurations.testImplementation.get())
configurations[sleighTest.runtimeOnlyConfigurationName].extendsFrom(configurations.testRuntimeOnly.get())
val testResources = tasks.register<Sync>("sleighTestResources") {
    from(sourceSets.main.get().output.resourcesDir)
    dependsOn(tasks.processResources)
    exclude("META-INF/services/io.github.nickji2019.kernelsymbolextractor.internal.decoder.Aarch64Decoder\$Factory")
    into(layout.buildDirectory.dir("sleigh-test/resources"))
}
tasks.register<Test>("sleighTest") {
    dependsOn(testResources, tasks.named(sleighTest.classesTaskName))
    testClassesDirs = sleighTest.output.classesDirs
    classpath = sleighTest.output + sourceSets.main.get().output.classesDirs + files(testResources) + configurations[sleighTest.runtimeClasspathConfigurationName]
    useJUnitPlatform()
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
}
tasks.register<Test>("packagedSleighTest") {
    dependsOn(tasks.jar, tasks.testClasses)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().output + files(tasks.jar) + configurations.testRuntimeClasspath.get()
    include("**/PackagedSleighTest.class")
    useJUnitPlatform()
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
}
