import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.api.tasks.testing.Test

plugins {
    `java-library`
    `maven-publish`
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

tasks.named<ProcessResources>("processResources") {
    dependsOn(rootProject.tasks.named("generateBuildIdentity"), rootProject.tasks.named("prepareLegalResources"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = "kernel-symbol-extractor"
            from(components["java"])
        }
    }
}
