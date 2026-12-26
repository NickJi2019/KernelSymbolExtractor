/* Declares KSE modules, dependency repositories and Maven Central publishing settings. */

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.gradleup.nmcp.settings").version("1.6.2")
}

nmcpSettings {
    centralPortal {
        username = providers.gradleProperty("mavenCentralUsername").orElse("").get()
        password = providers.gradleProperty("mavenCentralPassword").orElse("").get()
        publishingType = "AUTOMATIC"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "KernelSymbolExtractor"

include(
    ":engine",
    ":android",
    ":cli",
    ":cli-android",
)
