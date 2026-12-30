/* Resolves the standalone Java example from Maven Central. */

val stagedRepository = providers.gradleProperty("stagedRepository").orNull
dependencyResolutionManagement {
    repositories {
        if (stagedRepository != null) {
            exclusiveContent {
                forRepository { maven { url = uri(stagedRepository) } }
                filter { includeGroup("io.github.nickji2019") }
            }
        }
 mavenCentral() }
}
rootProject.name = "first-symbol-java"
