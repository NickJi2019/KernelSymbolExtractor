import org.gradle.api.tasks.SourceSetContainer

// Only the fault decorator replaces service discovery in this test task.
val sets = extensions.getByType<SourceSetContainer>()
val main = sets.getByName("main")
val sleigh = sets.create("sleighTest") {
    compileClasspath += main.output
    runtimeClasspath += main.output + main.runtimeClasspath
}
configurations[sleigh.implementationConfigurationName].extendsFrom(configurations.getByName("testImplementation"))
configurations[sleigh.runtimeOnlyConfigurationName].extendsFrom(configurations.getByName("testRuntimeOnly"))

val filtered = tasks.register<Sync>("sleighTestMainResources") {
    dependsOn(tasks.named("processResources"))
    from(main.output.resourcesDir)
    exclude("META-INF/services/io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder\$Factory")
    into(layout.buildDirectory.dir("sleigh-test/main-resources"))
}
tasks.register<Test>("sleighTest") {
    group = "verification"
    description = "Exercises the production SLEIGH adapter through a test-only fault decorator."
    dependsOn(filtered, tasks.named(sleigh.classesTaskName))
    testClassesDirs = sleigh.output.classesDirs
    classpath = sleigh.output + main.output.classesDirs + files(filtered) + configurations[sleigh.runtimeClasspathConfigurationName] + configurations.getByName("runtimeClasspath")
    javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    useJUnitPlatform()
}
