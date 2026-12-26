import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application") version "9.3.1"
}

val kseVersion = providers.gradleProperty("kseVersion").get()

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.sample.android"
    compileSdk = 37
    testBuildType = "release"
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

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
    // AndroidX runner references these annotations; R8 validates the test APK as well.
    androidTestCompileOnly("com.google.errorprone:error_prone_annotations:2.36.0")
}

tasks.register("verifyResolvedKseArtifacts") {
    group = "verification"
    notCompatibleWithConfigurationCache("Compares resolved consumer binaries with the current staging manifest")
    doLast {
        val runtime = configurations.getByName("releaseRuntimeClasspath")
        val actual =
            runtime.incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "io.github.nickji2019" }
                .associate { it.module to it.version }
        val expected =
            mapOf(
                "kernel-symbol-extractor" to kseVersion,
                "kernel-symbol-extractor-android" to kseVersion,
            )
        check(actual == expected) { "Resolved KSE artifacts are $actual, expected $expected" }
        val rootId = runtime.incoming.resolutionResult.rootComponent.get().id
        check(runtime.incoming.resolutionResult.allComponents.none { it.id is ProjectComponentIdentifier && it.id != rootId }) {
            "Project substitutions are not permitted in this consumer"
        }
        val manifest = Properties().apply {
            file(providers.gradleProperty("stagedRepository").get()).resolve("current-build.properties").inputStream().use { load(it) }
        }
        val artifacts = runtime.resolvedConfiguration.resolvedArtifacts.filter { it.moduleVersion.id.group == "io.github.nickji2019" }
        check(artifacts.size == 2)
        artifacts.forEach {
            val id = it.moduleVersion.id
            check(manifest.getProperty("${id.name}.gav") == "${id.group}:${id.name}:${id.version}")
            val digest = MessageDigest.getInstance("SHA-256").digest(it.file.readBytes()).joinToString("") { byte -> "%02x".format(byte) }
            check(manifest.getProperty("${id.name}.sha256") == digest) { "Resolved ${id.name} differs from this build" }
        }
    }
}
