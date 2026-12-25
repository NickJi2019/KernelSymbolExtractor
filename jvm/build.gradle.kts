import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.jvm.tasks.Jar
import java.io.File

plugins {
    `java-library`
    `maven-publish`
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
    withJavadocJar()
}

val sharedRoot = rootProject.layout.projectDirectory.dir("decoder-shared")
val sharedCpp = sharedRoot.dir("src/main/cpp")
val capstoneArchive = sharedCpp.file("vendor/capstone-5.0.9.tar.gz")
val extractedCapstone = layout.buildDirectory.dir("generated/capstone")
val nativeBuild = layout.buildDirectory.dir("native/cmake")
val nativeResources = layout.buildDirectory.dir("generated/native-resources/META-INF/native/macos-aarch64")
val nativeDylibName = "libkernel_symbol_extractor_decoder.dylib"
val nativeDylib = nativeResources.map { it.file(nativeDylibName) }

sourceSets {
    named("main") {
        java.srcDir(sharedRoot.dir("src/main/java"))
        resources.srcDir(sharedRoot.dir("src/main/resources"))
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/build-identity/kernel-symbol-extractor-jvm"))
        resources.srcDir(rootProject.layout.buildDirectory.dir("generated/legal-resources/kernel-symbol-extractor-jvm"))
    }
    named("test") {
        java.srcDir(sharedRoot.dir("src/test/java"))
    }
}

dependencies {
    api(project(":engine"))
    testImplementation(libs.junit.jupiter)
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:6.0.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.compilerArgs.add("-parameters")
}

tasks.withType<Javadoc>().configureEach {
    exclude("**/internal/**")
    options.encoding = "UTF-8"
}

val unpackCapstone = tasks.register<Sync>("unpackCapstone") {
    dependsOn(rootProject.tasks.named("verifySharedCapstoneProvenance"))
    from(tarTree(resources.gzip(capstoneArchive.asFile)))
    into(extractedCapstone)
}

val configureNativeDecoder = tasks.register<Exec>("configureNativeDecoder") {
    group = "build"
    description = "Configures the approved macOS arm64 Capstone decoder build."
    dependsOn(unpackCapstone)
    inputs.file(sharedCpp.file("CMakeLists.txt"))
    inputs.file(sharedCpp.file("decoder.cpp"))
    inputs.dir(extractedCapstone)
    outputs.file(nativeBuild.map { it.file("build.ninja") })
    doFirst {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        check((os.contains("mac") || os.contains("darwin")) && arch in setOf("aarch64", "arm64")) {
            "The JVM decoder native build supports macOS arm64 only; found $os/$arch."
        }
    }
    commandLine(
        "cmake", "-S", sharedCpp.asFile.absolutePath,
        "-B", nativeBuild.get().asFile.absolutePath,
        "-G", "Ninja",
        "-DCMAKE_BUILD_TYPE=Release",
        "-DCMAKE_OSX_ARCHITECTURES=arm64",
        "-DCAPSTONE_SOURCE_DIR=${extractedCapstone.get().dir("capstone-5.0.9").asFile.absolutePath}",
    )
}

val buildNativeDecoder = tasks.register<Exec>("buildNativeDecoder") {
    group = "build"
    description = "Builds the JVM arm64 native decoder."
    dependsOn(configureNativeDecoder)
    inputs.dir(nativeBuild)
    outputs.file(nativeBuild.map { it.file(nativeDylibName) })
    commandLine("cmake", "--build", nativeBuild.get().asFile.absolutePath, "--config", "Release", "--parallel", "1")
}

val stageNativeDecoder = tasks.register<Sync>("stageNativeDecoder") {
    dependsOn(buildNativeDecoder)
    from(nativeBuild.map { it.file(nativeDylibName) })
    into(nativeResources)
}

tasks.named<ProcessResources>("processResources") {
    from(stageNativeDecoder) {
        into("META-INF/native/macos-aarch64")
    }
    dependsOn(rootProject.tasks.named("generateBuildIdentity"), rootProject.tasks.named("prepareLegalResources"))
}

tasks.named<Jar>("sourcesJar") {
    from(sharedCpp) {
        into("decoder-shared/src/main/cpp")
    }
    from(sharedRoot.dir("src/main/resources/third-party/capstone")) {
        into("decoder-shared/src/main/resources/third-party/capstone")
    }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("release") {
            artifactId = "kernel-symbol-extractor-jvm"
            from(components["java"])
        }
    }
}
