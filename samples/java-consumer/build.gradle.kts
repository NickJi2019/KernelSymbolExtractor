import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.compile.JavaCompile

plugins {
    java
}

val kseVersion = providers.gradleProperty("kseVersion").get()

dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:$kseVersion")
    implementation("io.github.nickji2019:kernel-symbol-extractor-engine:$kseVersion")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.register("verifyResolvedKseArtifacts") {
    group = "verification"
    doLast {
        val actual =
            configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "io.github.nickji2019" }
                .associate { it.module to it.version }
        val expected = mapOf("kernel-symbol-extractor" to kseVersion,
            "kernel-symbol-extractor-engine" to kseVersion)
        check(actual == expected) { "Resolved KSE artifacts are $actual, expected $expected" }
    }
}

tasks.register("printTestRuntimeClasspath") {
    group = "verification"
    description = "Prints the test runtime classpath for direct process measurements."
    dependsOn(tasks.named("testClasses"))
    doLast {
        println(sourceSets["test"].runtimeClasspath.asPath)
    }
}

tasks.register<JavaExec>("verifyExternalProviderAnalyzerContract") {
    group = "verification"
    description = "Exercises declared and undeclared external provider results through the analyzer."
    dependsOn(tasks.named("classes"))
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.sample.JavaConsumerSmoke")
}
