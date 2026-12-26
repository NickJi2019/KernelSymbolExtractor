/* Resolves KSE from the staged repository for the independent JVM consumer. */

pluginManagement {
    repositories {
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
        mavenCentral()
    }
}

rootProject.name = "kernel-symbol-extractor-java-consumer"
