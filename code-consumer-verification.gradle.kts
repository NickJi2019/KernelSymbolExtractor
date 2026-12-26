import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.PublishingExtension
import groovy.json.JsonSlurper

// Build-only staging for the existing isolated consumer. This task never publishes.
gradle.projectsEvaluated {
    val pairs = listOf(project(":engine") to "mavenJava", project(":android") to "release")
    tasks.register("stageCodeConsumerArtifacts") {
        group = "verification"
        notCompatibleWithConfigurationCache("Reads generated publication metadata for local verification")
        for ((module, publication) in pairs) {
            dependsOn(module.tasks.named("generatePomFileFor${publication.replaceFirstChar(Char::uppercase)}Publication"))
            dependsOn(module.tasks.named("generateMetadataFileFor${publication.replaceFirstChar(Char::uppercase)}Publication"))
        }
        doLast {
            val repository = layout.buildDirectory.dir("code-consumer-repository").get().asFile
            val manifest = Properties()
            for ((module, publicationName) in pairs) {
                val publication = module.extensions.getByType<PublishingExtension>().publications.getByName(publicationName) as MavenPublication
                val prefix = "${publication.artifactId}-${publication.version}"
                val destination = File(repository, "${publication.groupId.replace('.', '/')}/${publication.artifactId}/${publication.version}")
                destination.mkdirs()
                val staged = mutableMapOf<String,File>()
                publication.artifacts.forEach { artifact ->
                    val classifier = artifact.classifier?.takeIf { it.isNotBlank() }?.let { "-$it" } ?: ""
                    val name = "$prefix$classifier.${artifact.extension}"
                    val target = File(destination,name)
                    artifact.file.copyTo(target,overwrite=true)
                    staged[name] = target
                    if (classifier.isEmpty()) {
                        manifest["${publication.artifactId}.gav"] = "${publication.groupId}:${publication.artifactId}:${publication.version}"
                        manifest["${publication.artifactId}.sha256"] = MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString("") { "%02x".format(it) }
                    }
                }
                val metadata = module.layout.buildDirectory.file("publications/$publicationName/module.json").get().asFile
                val json = JsonSlurper().parse(metadata) as Map<*,*>
                for (variant in json["variants"] as List<*>) {
                    for (entry in ((variant as Map<*,*>)["files"] as? List<*> ?: emptyList<Any>())) {
                        val item = entry as Map<*,*>
                        val name = item["url"] as String
                        check(name == item["name"] && '/' !in name && '\\' !in name)
                        val binary = staged[name] ?: error("Metadata references an unstaged artifact: $name")
                        check(binary.length() == (item["size"] as Number).toLong())
                        for ((key, algorithm) in mapOf("sha512" to "SHA-512", "sha256" to "SHA-256", "sha1" to "SHA-1", "md5" to "MD5")) {
                            check(item[key] == MessageDigest.getInstance(algorithm).digest(binary.readBytes()).joinToString("") { "%02x".format(it) }) {
                                "Metadata digest mismatch: $name/$key"
                            }
                        }
                    }
                }
                metadata.copyTo(File(destination,"$prefix.module"),overwrite=true)
                module.layout.buildDirectory.file("publications/$publicationName/pom-default.xml").get().asFile.copyTo(File(destination,"$prefix.pom"),overwrite=true)
            }
            File(repository,"current-build.properties").outputStream().use { manifest.store(it,"Local verification inputs; not a published release") }
        }
    }
}
