/* Exercises the staged Android artifact in an independent app with release shrinking enabled. */

plugins {
    id("com.android.application") version "9.3.1"
}

val kseVersion = providers.gradleProperty("kseVersion").get()

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.sample.android"
    sourceSets.getByName("main").java.srcDir("../code-rules/java")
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
