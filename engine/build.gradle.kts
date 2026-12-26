plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.kotlin.jvm)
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
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    filesMatching("META-INF/kernel-symbol-extractor/kernel-symbol-extractor/build-identity.json") {
        expand(
            mapOf(
                "groupId" to project.group.toString(),
                "version" to project.version.toString(),
            ),
        )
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
            }
        }
    }
}
