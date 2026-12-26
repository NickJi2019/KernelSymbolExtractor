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

// Only the test JVM injects allocation failures into ByteChunk.
val allocationAgent = tasks.register<Jar>("byteChunkAllocationAgentJar") {
    archiveFileName.set("byte-chunk-allocation-agent.jar")
    destinationDirectory.set(layout.buildDirectory.dir("test-agent"))
    from(sourceSets.test.get().output) {
        include("io/github/nickji2019/kernelsymbolextractor/ByteChunkAllocationAgent*.class")
    }
    manifest.attributes["Premain-Class"] = "io.github.nickji2019.kernelsymbolextractor.ByteChunkAllocationAgent"
}

tasks.test {
    useJUnitPlatform()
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
    repositories {
        maven {
            name = "central"
            url = uri(rootProject.layout.buildDirectory.dir("maven-central-repository"))
        }
    }
}

signing {
    useInMemoryPgpKeys(
        providers.gradleProperty("signingKey").orNull,
        providers.gradleProperty("signingPassword").orNull,
    )
    setRequired(providers.gradleProperty("releaseSigning").orNull == "true")
    sign(publishing.publications)
}
