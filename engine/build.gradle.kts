import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.api.tasks.testing.Test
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
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/build-identity/kernel-symbol-extractor-engine"))
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/legal-resources/kernel-symbol-extractor-engine"))
    }
}

dependencies {
    api(project(":api"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgs.addAll(listOf("--add-modules", "jdk.jdi"))
}

tasks.withType<Javadoc>().configureEach {
    exclude("**/internal/bridge/**")
}

tasks.named<ProcessResources>("processResources") {
    dependsOn(rootProject.tasks.named("generateBuildIdentity"), rootProject.tasks.named("prepareLegalResources"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--add-modules=jdk.jdi")
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = "kernel-symbol-extractor-engine"
            from(components["java"])
        }
    }
}
