pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri("../../../build/staging-deploy") } }
            filter { includeGroup("io.github.nickji2019") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "first-symbol-android"
