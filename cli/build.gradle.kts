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
