plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
    signing
}

evaluationDependsOn(":engine")
val sleighEngine = project(":engine")

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.android"
    compileSdk = 37
    defaultConfig {
        minSdk = 31
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("../engine/src/main/resources/META-INF/proguard/kse-sleigh.pro")
    }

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

abstract class SleighLegalCopy : Copy() {
    @get:OutputDirectory abstract val generatedDirectory: DirectoryProperty
    init { into(generatedDirectory) }
}
val backendLegal = tasks.register<SleighLegalCopy>("stageSleighLegal") {
    dependsOn(sleighEngine.tasks.named("bundleSleighBackend"))
    into("META-INF/kernel-symbol-extractor/android/sleigh/legal") {
        from(sleighEngine.layout.buildDirectory.dir("sleigh/java-resources/META-INF/kernel-symbol-extractor/sleigh/legal"))
    }
    generatedDirectory.set(layout.buildDirectory.dir("generated/sleigh-legal"))
}
androidComponents.onVariants { variant ->
    variant.sources.resources?.addGeneratedSourceDirectory(backendLegal, SleighLegalCopy::generatedDirectory)
}
tasks.configureEach {
    if (name == "preBuild") dependsOn(backendLegal)
}
val linkageClasses = tasks.register<JavaCompile>("compileJvmLinkageTestJava") {
    source("src/jvmLinkageTest/java")
    classpath = files()
    options.release.set(17)
    destinationDirectory.set(layout.buildDirectory.dir("classes/jvmLinkageTest"))
}
val linkageJar = tasks.register<Jar>("jvmLinkageTestJar") {
    from(linkageClasses)
    archiveFileName.set("jvm-linkage-test.jar")
    destinationDirectory.set(layout.buildDirectory.dir("jvmLinkageTest"))
}

dependencies {
    api(project(":engine"))
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(files(linkageJar))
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
}

apply(from = rootProject.file("release-signing.gradle.kts"))
