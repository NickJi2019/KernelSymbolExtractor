/* Packages the command-line application, its JSON schemas and distribution tests. */

plugins { application }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
application {
    applicationName = "kse"
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.cli.Main")
}
dependencies {
    implementation(project(":engine"))
    implementation(libs.jackson.core)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
sourceSets.test {
    java.srcDir(rootProject.file("samples/code-rules/java"))
    resources.srcDir(rootProject.file("samples/code-rules/requests"))
}

tasks.test {
    useJUnitPlatform()
    exclude("**/DistributionTest.class")
}
distributions.main { contents { from(rootProject.file("LICENSE")) } }

val generatedSchemas = layout.buildDirectory.dir("generated/resources/schema")
val generateSchemas = tasks.register<JavaExec>("generateSchemas") {
    dependsOn(tasks.compileJava)
    classpath = files(sourceSets.main.get().output.classesDirs, configurations.runtimeClasspath)
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.cli.Schemas")
    args(generatedSchemas.get().asFile.absolutePath)
    outputs.dir(generatedSchemas)
}
sourceSets.main { resources.srcDir(generatedSchemas) }
tasks.processResources { dependsOn(generateSchemas) }

val distributionTest = tasks.register<Test>("distributionTest") {
    useJUnitPlatform()
    dependsOn(tasks.installDist)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("*DistributionTest") }
    systemProperty("kse.cli.distribution", layout.buildDirectory.dir("install/kse").get().asFile.absolutePath)
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }
    javaLauncher.set(launcher)
    systemProperty("kse.cli.javaHome", launcher.get().metadata.installationPath.asFile.absolutePath)
}
tasks.named("check") { dependsOn(distributionTest) }

// Opt-in desktop Native Image experiment; ordinary library and CLI builds do not depend on it.
val aot = sourceSets.create("aot") {
    compileClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
    runtimeClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
}
val nativeMetadata = layout.buildDirectory.file("native/metadata/reflect-config.json")
val generateNativeMetadata = tasks.register<JavaExec>("generateNativeMetadata") {
    dependsOn(tasks.named(aot.classesTaskName))
    classpath = aot.runtimeClasspath
    mainClass.set("io.github.nickji2019.kernelsymbolextractor.cli.NativeMetadata")
    args(nativeMetadata.get().asFile.absolutePath)
    outputs.file(nativeMetadata)
}
val nativePlatform = providers.gradleProperty("aotPlatform")
val nativeDirectory = layout.buildDirectory.dir("native/bin")
val nativeExecutable = nativeDirectory.map { it.file(if (System.getProperty("os.name").startsWith("Windows")) "kse.exe" else "kse") }
val nativeCompile = tasks.register<Exec>("nativeCompile") {
    dependsOn(tasks.jar, generateNativeMetadata)
    inputs.files(sourceSets.main.get().runtimeClasspath, nativeMetadata)
    outputs.file(nativeExecutable)
    doFirst {
        nativeDirectory.get().asFile.mkdirs()
        val windows = System.getProperty("os.name").startsWith("Windows")
        val compiler = file(System.getenv("JAVA_HOME") + "/bin/native-image" + if (windows) ".cmd" else "")
        commandLine(listOf(compiler.absolutePath, "--no-fallback", "-march=compatibility", "-J-Xmx4g",
            "-H:ReflectionConfigurationFiles=${nativeMetadata.get().asFile.absolutePath}",
            "-H:IncludeResources=META-INF/kernel-symbol-extractor/.*",
            "-cp", sourceSets.main.get().runtimeClasspath.asPath,
            application.mainClass.get(), "-o", nativeDirectory.get().file("kse").asFile.absolutePath))
    }
}
val nativeSmoke = tasks.register<Test>("nativeSmoke") {
    dependsOn(nativeCompile, tasks.testClasses)
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("*DistributionTest") }
    systemProperty("kse.cli.native", nativeExecutable.get().asFile.absolutePath)
}
tasks.register<Zip>("nativeDistZip") {
    dependsOn(nativeSmoke)
    archiveFileName.set(nativePlatform.map { "kse-aot-$it.zip" })
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(nativeExecutable) { filePermissions { unix("rwxr-xr-x") } }
    from(rootProject.files("LICENSE", "NOTICE"))
    // Retain the upstream notices of every embedded dependency, including SLEIGH.
    configurations.runtimeClasspath.get().forEach { dependency ->
      from(zipTree(dependency)) {
        into("licenses/${dependency.name}")
        include("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*license*", "META-INF/*notice*",
            "META-INF/kernel-symbol-extractor/sleigh/legal/**", "META-INF/kernel-symbol-extractor/sleigh/README.md")
        includeEmptyDirs = false
      }
    }
}
