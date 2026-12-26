import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import groovy.json.JsonSlurper
import javax.xml.parsers.DocumentBuilderFactory

// Same ownership/cleanup algorithm used by the completed J1 ART gate.
fun finishOwnedConsumerProcess(process: Process, cleanup: List<() -> Unit>, primary: Throwable? = null) {
    val failures = mutableListOf<Throwable>()
    var interrupted = Thread.interrupted()
    fun attempt(action: () -> Unit) {
        try { action() } catch (failure: Throwable) {
            failures += failure
            if (failure is InterruptedException) interrupted = true
        } finally { if (Thread.interrupted()) interrupted = true }
    }
    try {
        cleanup.forEach { attempt(it) }
        attempt {
            if (process.isAlive) process.destroy()
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                check(process.waitFor(10, TimeUnit.SECONDS)) { "Owned consumer process did not exit" }
            }
            check(!process.isAlive)
        }
    } finally {
        if (process.isAlive) attempt {
            process.destroyForcibly()
            check(process.waitFor(10, TimeUnit.SECONDS) && !process.isAlive)
        }
        if (interrupted) Thread.currentThread().interrupt()
    }
    if (failures.isNotEmpty()) {
        val failure = primary ?: GradleException("Consumer process cleanup failed")
        failures.filter { it !== failure }.forEach(failure::addSuppressed)
        if (primary == null) throw failure
    }
}

// Own only the read-only emulator processes started by this task. Never stop an existing device.
tasks.register("verifyReleaseAndroidConsumerDevices") {
    group = "verification"
    description = "Runs the independently resolved, R8-minified consumer on owned API31 and API35/16K emulators."
    dependsOn("verifyReleaseAndroidConsumer")
    notCompatibleWithConfigurationCache("Owns temporary emulator processes and reads current consumer reports")
    doLast {
        val sdk = File(System.getenv("ANDROID_HOME") ?: error("ANDROID_HOME required"))
        val adb = File(sdk,"platform-tools/adb").absolutePath
        val work = layout.buildDirectory.dir("release-consumers/device-results").get().asFile.apply { mkdirs() }
        val run = rootProject.extra["kseAndroidConsumerRun"] as File
        fun execute(arguments: List<String>, seconds: Long = 60, environment: Map<String,String> = emptyMap()): String {
            val log = Files.createTempFile(work.toPath(), "command-", ".log").toFile()
            var process: Process? = null
            var primary: Throwable? = null
            try {
                process = ProcessBuilder(arguments).apply { environment().putAll(environment) }
                    .redirectErrorStream(true).redirectOutput(log).start()
                process.outputStream.close()
                check(process.waitFor(seconds, TimeUnit.SECONDS)) { "Consumer verification command timed out" }
                val text = log.readText()
                check(process.exitValue() == 0) { "Consumer verification command failed: $text" }
                return text
            } catch (failure: Throwable) { primary = failure; throw failure
            } finally {
                val owned = process
                if (owned != null) finishOwnedConsumerProcess(owned, listOf({ check(!log.exists() || log.delete()) }), primary)
                else check(!log.exists() || log.delete())
            }
        }
        val avdHome = Files.createTempDirectory(work.toPath(), "avds-").toFile()
        val preferences = File(avdHome,"preferences").apply { mkdirs() }
        val avdEnvironment = mapOf("ANDROID_AVD_HOME" to avdHome.absolutePath, "ANDROID_USER_HOME" to preferences.absolutePath)
        for ((api, tag, port, page) in listOf(listOf("31","google_apis","5580","4096"), listOf("35","google_apis_ps16k","5582","16384"))) {
            val avd = "kse_java_api$api"
            execute(listOf(File(sdk,"cmdline-tools/latest/bin/avdmanager").absolutePath,"create","avd","--name",avd,
                "--package","system-images;android-$api;$tag;arm64-v8a","--device","pixel_5","--path",File(avdHome,"$avd.avd").absolutePath),
                environment = avdEnvironment)
            val serial = "emulator-$port"
            check(execute(listOf(adb,"devices")).lines().none { it.startsWith(serial) }) { "Verification serial already occupied" }
            val log = File(work,"emulator-api$api.log")
            val emulator = ProcessBuilder(File(sdk,"emulator/emulator").absolutePath,"-avd",avd,"-port",port,
                "-read-only","-no-snapshot","-no-window","-no-audio","-cores","2").apply { environment().putAll(avdEnvironment) }.redirectErrorStream(true).start()
            val booted = CompletableFuture<Unit>()
            val outputReader = Thread({
                try {
                    emulator.inputStream.bufferedReader().use { reader ->
                        log.bufferedWriter().use { writer ->
                            reader.forEachLine { line ->
                                writer.appendLine(line); writer.flush()
                                if (line.contains("Boot completed in ")) booted.complete(Unit)
                            }
                        }
                    }
                    booted.completeExceptionally(GradleException("Emulator exited before boot completed"))
                } catch (failure: Throwable) { booted.completeExceptionally(failure) }
            }, "kse-consumer-emulator-log").apply { start() }
            var primary: Throwable? = null
            var verifiedOwner = false
            try {
                execute(listOf(adb,"-s",serial,"wait-for-device"))
                check(emulator.isAlive) { "Owned emulator exited" }
                check(execute(listOf(adb,"-s",serial,"emu","avd","name")).lineSequence().first().trim() == avd)
                verifiedOwner = true
                booted.get(120, TimeUnit.SECONDS)
                check(execute(listOf(adb,"-s",serial,"shell","getprop","sys.boot_completed")).trim() == "1")
                check(execute(listOf(adb,"-s",serial,"shell","getprop","ro.build.version.sdk")).trim() == api)
                check(execute(listOf(adb,"-s",serial,"shell","getconf","PAGE_SIZE")).trim() == page)
                // Boot completion is event-driven; adb online alone is not package-manager readiness.
                val output = execute(listOf(rootProject.file("gradlew").absolutePath,"--no-daemon","--no-configuration-cache","--console=plain",
                    "--gradle-user-home",File(run,"gradle-home").absolutePath,"--project-cache-dir",File(run,"project-cache").absolutePath,
                    "-p",rootProject.file("samples/android-consumer").absolutePath,"-PkseVersion=${project.version}",
                    "-PstagedRepository=${layout.buildDirectory.dir("code-consumer-repository").get().asFile}",
                    "connectedReleaseAndroidTest"), 300, mapOf("ANDROID_SERIAL" to serial))
                File(work,"consumer-api$api.log").writeText(output)
                val reports = fileTree("samples/android-consumer/build/outputs/androidTest-results/connected/release") { include("**/TEST-*.xml") }.files
                check(reports.isNotEmpty()) { "Missing instrumentation report" }
                var tests = 0; var failures = 0; var errors = 0; var skipped = 0
                val parser = DocumentBuilderFactory.newInstance().apply {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)
                }.newDocumentBuilder()
                reports.forEach { report ->
                    val suite = parser.parse(report).documentElement
                    tests += suite.getAttribute("tests").toInt()
                    failures += suite.getAttribute("failures").toInt()
                    errors += suite.getAttribute("errors").toInt()
                    skipped += suite.getAttribute("skipped").ifBlank { "0" }.toInt()
                }
                check(tests == 1 && failures == 0 && errors == 0 && skipped == 0) { "Unexpected instrumentation counts: $tests/$failures/$errors/$skipped" }
                val metadata = JsonSlurper().parse(rootProject.file("samples/android-consumer/build/outputs/apk/release/output-metadata.json")) as Map<*,*>
                val apkName = ((metadata["elements"] as List<*>).single() as Map<*,*>)["outputFile"] as String
                val apk = rootProject.file("samples/android-consumer/build/outputs/apk/release/$apkName")
                val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
                File(work,"api$api.properties").writeText("api=$api\npageSize=$page\ntests=$tests\nfailures=$failures\nerrors=$errors\nskipped=$skipped\napk.sha256=$sha\n")
                logger.lifecycle("Java SLEIGH consumer API{} / {} page: tests={}, failures=0, errors=0, skipped=0, APK={}",api,page,tests,sha)
            } catch (failure: Throwable) { primary = failure; throw failure
            } finally {
                val cleanup = if (verifiedOwner) listOf<() -> Unit>({ execute(listOf(adb,"-s",serial,"emu","kill"),10) }) else emptyList()
                var cleanupFailure: Throwable? = null
                try { finishOwnedConsumerProcess(emulator, cleanup, primary) }
                catch (failure: Throwable) { cleanupFailure = failure; throw failure }
                finally {
                    var interrupted = Thread.interrupted()
                    try {
                        outputReader.join(10000)
                        check(!outputReader.isAlive) { "Emulator log reader did not exit" }
                    } catch (failure: Throwable) {
                        if (failure is InterruptedException) interrupted = true
                        val pending = primary ?: cleanupFailure
                        if (pending == null) throw failure else pending.addSuppressed(failure)
                    } finally { if (interrupted) Thread.currentThread().interrupt() }
                }
            }
        }
    }
}
