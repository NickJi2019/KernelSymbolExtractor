/* Configures plugin and library repositories for the standalone Android example. */

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
val stagedRepository = providers.gradleProperty("stagedRepository").orNull
dependencyResolutionManagement {
    repositories {
        if (stagedRepository != null) {
            exclusiveContent {
                forRepository { maven { url = uri(stagedRepository) } }
                filter { includeGroup("io.github.nickji2019") }
            }
        }

        google()
        mavenCentral()
    }
}
rootProject.name = "first-symbol-android"
