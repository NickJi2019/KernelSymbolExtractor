plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
    signing
}

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.android"
    compileSdk = 37

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

dependencies {
    api(project(":engine"))
    testImplementation("junit:junit:4.13.2")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "kernel-symbol-extractor-android"
            pom {
                name.set("Kernel Symbol Extractor")
                description.set(
                    "Provides Java object APIs for extracting kernel type, symbol, initialized object, " +
                            "device-tree, and physical-layout evidence from kernel artifacts and metadata.",
                )
                url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
                licenses {
                    license {
                        name.set("Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        distribution.set("repo")
                    }
                }
                developers {
                    developer {
                        id.set("nickji2019")
                        name.set("Nick Ji")
                        email.set("nickji2019@outlook.com")
                        url.set("https://github.com/NickJi2019")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/NickJi2019/KernelSymbolExtractor.git")
                    developerConnection.set("scm:git:ssh://git@github.com:NickJi2019/KernelSymbolExtractor.git")
                    url.set("https://github.com/NickJi2019/KernelSymbolExtractor")
                    tag.set("HEAD")
                }
            }
            afterEvaluate {
                from(components["release"])
            }
        }
    }
    repositories {
        maven {
            name = "central"
            url = uri(rootProject.layout.buildDirectory.dir("maven-central-repository"))
        }
    }
}

signing {
    useInMemoryPgpKeys(
        providers.gradleProperty("signingKey").orNull,
        providers.gradleProperty("signingPassword").orNull,
    )
    setRequired(providers.gradleProperty("releaseSigning").orNull == "true")
    sign(publishing.publications)
}
