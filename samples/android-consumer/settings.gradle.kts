/* Resolves KSE from the staged repository for the independent Android consumer. */

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

val stagedRepositoryPath =
    providers.gradleProperty("stagedRepository").orNull
        ?: error("The stagedRepository property is required.")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "kseStaging"
                    url = uri(stagedRepositoryPath)
                }
            }
            filter {
                includeGroup("io.github.nickji2019")
            }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "kernel-symbol-extractor-android-consumer"
