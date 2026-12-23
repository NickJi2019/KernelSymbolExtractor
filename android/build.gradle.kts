import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction
import java.security.MessageDigest
import java.io.File
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

val externalAndroidBuildOptIn = gradle.startParameter.projectProperties["kse.externalAndroidBuild"]

abstract class VerifyCapstoneProvenanceTask : DefaultTask() {
    @get:InputFile abstract val archive: RegularFileProperty
    @get:InputFile abstract val license: RegularFileProperty
    @get:InputFile abstract val lock: RegularFileProperty

    @TaskAction fun verify() {
        val pinned = Properties().apply { lock.get().asFile.inputStream().use { input -> load(input) } }
        check(pinned.getProperty("tag") == "5.0.9" &&
                pinned.getProperty("peeledCommit") == "022575848782a4801fd150fdbc927effcbca0864") {
            "Capstone provenance lock does not identify the approved source"
        }
        fun digest(file: java.io.File): String =
            MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }
        check(digest(archive.get().asFile) == pinned.getProperty("archiveSha256")) {
            "Capstone source archive differs from locked 5.0.9 tag archive"
        }
        check(digest(license.get().asFile) == pinned.getProperty("licenseSha256")) {
            "Capstone LICENSE.TXT differs from vendored source"
        }
    }
}

abstract class VerifyAndroidNativeAarTask : DefaultTask() {
    @get:InputFile abstract val aar: RegularFileProperty
    @get:InputFile abstract val licenseSource: RegularFileProperty

    @TaskAction fun verify() {
        ZipFile(aar.get().asFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            check(names.filter { it.startsWith("jni/") && it.endsWith(".so") } ==
                    listOf("jni/arm64-v8a/libkernel_symbol_extractor_decoder.so")) {
                "Android AAR must carry exactly one arm64-v8a decoder DSO"
            }
            val license = "assets/third-party/capstone/LICENSE.TXT"
            val notice = "assets/third-party/capstone/NOTICE"
            check(license in names && notice in names) { "Capstone license or notice missing from AAR" }
            check(zip.getInputStream(zip.getEntry(license)).use { it.readBytes() }
                .contentEquals(licenseSource.get().asFile.readBytes())) {
                "Capstone license in AAR differs from locked source"
            }
        }
    }
}

android {
    namespace = "io.github.nickji2019.kernelsymbolextractor.android"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments.add("-DCAPSTONE_SOURCE_DIR=${layout.buildDirectory.dir("generated/capstone/capstone-5.0.9").get().asFile.absolutePath}")
            }
        }
    }

    ndkVersion = "30.0.16248370"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
            if (externalAndroidBuildOptIn == "true") {
                val approvedCheckout = File(
                    "/Users/nickji/Documents/Program/Project/KernelSymbolExtractor",
                ).canonicalFile
                require(rootProject.rootDir.canonicalFile == approvedCheckout) {
                    "External Android CMake staging is limited to the approved KernelSymbolExtractor checkout."
                }
                buildStagingDirectory = File(
                    "/Users/nickji/.codex/builds/KernelSymbolExtractor/android-cxx",
                )
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        named("main") {
            resources.directories.add(
                rootProject.layout.buildDirectory.dir("generated/build-identity/kernel-symbol-extractor-android").get().asFile.absolutePath,
            )
            resources.directories.add(
                rootProject.layout.buildDirectory.dir("generated/legal-resources/kernel-symbol-extractor-android").get().asFile.absolutePath,
            )
        }
        named("androidTest") {
            assets.directories.add(rootProject.file("docs/testing").absolutePath)
        }
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

val capstoneArchive = layout.projectDirectory.file("src/main/cpp/vendor/capstone-5.0.9.tar.gz")
val capstoneLicense = layout.projectDirectory.file("src/main/assets/third-party/capstone/LICENSE.TXT")
val capstoneLock = layout.projectDirectory.file("src/main/cpp/vendor/capstone-5.0.9.properties")
val verifyCapstoneProvenance = tasks.register<VerifyCapstoneProvenanceTask>("verifyCapstoneProvenance") {
    archive.set(capstoneArchive)
    license.set(capstoneLicense)
    lock.set(capstoneLock)
}

val unpackCapstone = tasks.register<org.gradle.api.tasks.Sync>("unpackCapstone") {
    dependsOn(verifyCapstoneProvenance)
    from(tarTree(resources.gzip(capstoneArchive.asFile)))
    into(layout.buildDirectory.dir("generated/capstone"))
}

tasks.register<VerifyAndroidNativeAarTask>("verifyAndroidNativeAar") {
    dependsOn(tasks.named("assembleRelease"))
    aar.set(layout.buildDirectory.file("outputs/aar/android-release.aar"))
    licenseSource.set(capstoneLicense)
}

val androidJavadoc = tasks.register<Javadoc>("androidJavadoc") {
    exclude("**/internal/**")
    setSource(android.sourceSets.getByName("main").java.srcDirs)
    classpath = configurations.getByName("releaseCompileClasspath")
    destinationDir = layout.buildDirectory.dir("docs/android-javadoc").get().asFile
    options.encoding = "UTF-8"
}

val androidJavadocJar = tasks.register<Jar>("androidJavadocJar") {
    archiveClassifier.set("javadoc")
    dependsOn(androidJavadoc)
    from(androidJavadoc.map { it.destinationDir })
}

// Compile against Java 17 like :engine. Android stubs would select different ByteBuffer returns.
val compileJvmLinkageTest = tasks.register<JavaCompile>("compileJvmLinkageTest") {
    source("src/jvmLinkageTest/java")
    classpath = files()
    options.release.set(17)
    destinationDirectory.set(layout.buildDirectory.dir("jvmLinkageTest/classes"))
}

val jvmLinkageTestJar = tasks.register<Jar>("jvmLinkageTestJar") {
    from(compileJvmLinkageTest.flatMap { it.destinationDirectory })
    destinationDirectory.set(layout.buildDirectory.dir("jvmLinkageTest"))
    archiveFileName.set("jvm-linkage-test.jar")
}

dependencies {
    api(project(":engine"))
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(files(jvmLinkageTestJar.flatMap { it.archiveFile }))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

tasks.configureEach {
    if (name.startsWith("configureCMake") ||
        name.startsWith("externalNativeBuild") && !name.startsWith("externalNativeBuildClean")) {
        dependsOn(unpackCapstone)
    }
    if (name.startsWith("process") && name.endsWith("JavaRes")) {
        dependsOn(rootProject.tasks.named("generateBuildIdentity"), rootProject.tasks.named("prepareLegalResources"))
    }
}

afterEvaluate {
    tasks.named<Javadoc>("androidJavadoc") {
        val releaseClasses = tasks.named<JavaCompile>("compileReleaseJavaWithJavac")
        dependsOn(releaseClasses)
        classpath += files(releaseClasses.flatMap { it.destinationDirectory })
    }
    publishing {
        publications {
            create<MavenPublication>("release") {
                artifactId = "kernel-symbol-extractor-android"
                from(components["release"])
                artifact(androidJavadocJar)
            }
        }
    }
}
