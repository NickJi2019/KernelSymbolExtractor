import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    id("com.android.application") version "9.3.1"
}

val kseVersion = providers.gradleProperty("kseVersion").get()

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.sample.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.nickji2019.kernelsymbolextractor.sample.android"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:$kseVersion")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
}

tasks.register("verifyResolvedKseArtifacts") {
    group = "verification"
    doLast {
        val actual =
            configurations.getByName("debugRuntimeClasspath").incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "io.github.nickji2019" }
                .associate { it.module to it.version }
        val expected =
            mapOf(
                "kernel-symbol-extractor" to kseVersion,
                "kernel-symbol-extractor-android" to kseVersion,
            )
        check(actual == expected) { "Resolved KSE artifacts are $actual, expected $expected" }
    }
}
