/* Builds the Android example using shared queries and the bundled fixtures as assets. */

plugins {
    id("com.android.application") version "9.3.1"
}

android {
    namespace = "example.firstsymbol"
    compileSdk = 37
    defaultConfig {
        minSdk = 31
        targetSdk = 37
    }
    sourceSets["main"].java.srcDir("../common")
    sourceSets["main"].assets.srcDir("../shared")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor-android:1.1.0")
}
