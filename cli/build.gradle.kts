import java.security.MessageDigest
import java.util.zip.ZipFile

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
val verifyJsonDependency = tasks.register("verifyJsonDependency") {
    val jars = configurations.runtimeClasspath
    inputs.files(jars)
    doLast {
        val dependency = jars.get().resolvedConfiguration.resolvedArtifacts.single {
            it.moduleVersion.id.group == "com.fasterxml.jackson.core" && it.name == "jackson-core"
        }
        check(dependency.moduleVersion.id.version == "2.23.1")
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(dependency.file.readBytes()).joinToString("") { "%02x".format(it) }
        check(hash == "1c12e69c46a89eef0d503b7e34bf9c9571e7e1d1b01e700b64bfea6f09c9b0c2")
        ZipFile(dependency.file).use { zip ->
            for (entry in listOf("META-INF/LICENSE", "META-INF/NOTICE", "META-INF/FastDoubleParser-LICENSE",
                "META-INF/FastDoubleParser-ThirdParty-LICENSE", "META-INF/Schubfach-LICENSE"))
                check(zip.getEntry(entry) != null) { "Missing JSON dependency notice" }
        }
    }
}
tasks.test { useJUnitPlatform(); dependsOn(verifyJsonDependency); exclude("**/DistributionTest.class") }
tasks.named("check") { dependsOn(verifyJsonDependency) }
tasks.named("startScripts") { dependsOn(verifyJsonDependency) }
distributions.main { contents { from(rootProject.file("LICENSE")) } }

val generatedSchemas = layout.buildDirectory.dir("generated/resources/schema")
val generateSchemas = tasks.register<JavaExec>("generateSchemas") {
    dependsOn(tasks.compileJava)
    classpath = files(sourceSets.main.get().output.classesDirs, configurations.runtimeClasspath)
    mainClass.set("io.github.nickji2019.kernelsymbolextractor/cli/Schemas".replace('/', '.'))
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
