/* Packages the Android shell distribution using the APK produced by the Android plugin. */

plugins {
    alias(libs.plugins.android.application)
    distribution
}

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.cli.shell"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.nickji2019.kernelsymbolextractor.cli.shell"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = project.version.toString()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":cli")) }

// AGP owns DEX compilation and resource merging. The unsigned APK is a shell classpath container.
distributions.main {
    distributionBaseName.set("kse-android")
    contents {
        from(layout.buildDirectory.dir("outputs/apk/release")) {
            include("*-unsigned.apk")
            rename { "kse.jar" }
            into("lib")
        }
        from("src/main/dist/kse") {
            into("bin")
            filePermissions { unix("0755") }
        }
        from(rootProject.files("LICENSE", "NOTICE"))
    }
}
tasks.withType<AbstractCopyTask>().matching { it.name in setOf("installDist", "distZip", "distTar") }
    .configureEach { dependsOn("assembleRelease") }
