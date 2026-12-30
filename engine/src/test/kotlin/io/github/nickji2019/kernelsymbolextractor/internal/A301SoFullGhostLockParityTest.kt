/*
 * Checks full GhostLock production-profile parity against the A301SO boot image.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.PreparedAnalyzerTestSupport
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/** Real boot to production-profile acceptance gate; missing caller rules remain visible. */
internal class A301SoFullGhostLockParityTest {
    /** Creates an artifact source backed by the supplied path. */
    private fun source(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            /** Returns the file source's byte length. */
            override fun size() = file.length()

            /** Reads a byte range from the file source. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val bytes = ByteArray(length)
                file.seek(offset)
                file.readFully(bytes)
                return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            /** Closes the file source. */
            override fun close() = file.close()
        }
    }

    /** Extracts production profile values from the image at the supplied path. */
    private fun productionValues(path: Path): Map<String, String> {
        val values = linkedMapOf<String, String>()
        val scopes = ArrayList<String>()
        for (raw in Files.readAllLines(path)) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.endsWith('{')) {
                scopes += line.removeSuffix("{").trim()
            } else if (line == "}") {
                check(scopes.isNotEmpty())
                scopes.removeAt(scopes.lastIndex)
            } else {
                val parts = line.split('=', limit = 2)
                check(parts.size == 2) { "Unrecognized production profile row: $line" }
                val key = (scopes + parts[0].trim()).joinToString(".")
                check(values.put(key, parts[1].trim().removeSurrounding("\"")) == null)
            }
        }
        check(scopes.isEmpty())
        assertEquals(54, values.size)
        return values
    }

    /** Formats a fact value as a numeric string for comparison. */
    private fun number(value: FactValue): String =
        when (value) {
            is FactValue.OffsetValue -> value.value().toBits().toString()
            is FactValue.AddressValue -> value.value().toBits().toString()
            else -> error("Unexpected direct fact: $value")
        }

    /** Selects the uniquely named member from a structure value. */
    private fun member(objectValue: InitializedValue.StructValue, name: String): MemberResult =
        objectValue.members().single { it.layout().name() == name }

    /** Converts an initialized scalar value to its bit representation. */
    private fun bits(value: InitializedValue): Long =
        when (value) {
            is InitializedValue.PointerValue -> value.bits().toBits()
            is InitializedValue.IntegerValue -> value.bits().toBits()
            is InitializedValue.StructValue -> {
                val array =
                    ((value.members().single().read() as MemberResult.Value).value()
                        as InitializedValue.ArrayValue)
                check(array.elements().size == 2)
                array.elements().foldIndexed(0L) { index, acc, item ->
                    acc or
                        ((item as InitializedValue.IntegerValue).bits().toBits() shl (index * 32))
                }
            }

            else -> error("Unusable initialized value: $value")
        }

    /** Verifies the complete real-boot projection equals the production profile. */
    @Test
    fun completeRealBootProjectionMustEqualProductionProfile() {
        val imageText = System.getenv("KSE_TEST_BOOT_IMAGE")
        val profileText = System.getenv("KSE_GHOSTLOCK_PROFILE")
        assumeTrue(imageText != null && profileText != null)
        val image = Path.of(imageText!!)
        val profile = Path.of(profileText!!)
        assumeTrue(Files.isRegularFile(image) && Files.isRegularFile(profile))
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(image).use { stream ->
            val bytes = ByteArray(1 shl 20)
            while (true) {
                val count = stream.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        assertEquals(
            "5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027",
            digest.digest().joinToString("") { "%02x".format(it) })
        val expected = productionValues(profile)

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val queries = linkedMapOf<String, FactQuery<*>>()
        for (field in
            listOf(
                "prio",
                "normal_prio",
                "sched_task_group",
                "pi_lock",
                "pi_waiters",
                "pi_top_task",
                "pi_blocked_on",
                "pid",
                "tgid",
                "atomic_flags",
                "real_cred",
                "cred",
                "comm",
                "tasks",
                "seccomp")) queries["task_struct.$field"] =
            FactQuery.memberOffset("task_struct", listOf(field), policy)
        queries["route.multicast_waiter.task_offset"] =
            FactQuery.memberOffset("rt_mutex_waiter", listOf("task"), policy)
        queries["route.multicast_waiter.lock_offset"] =
            FactQuery.memberOffset("rt_mutex_waiter", listOf("lock"), policy)
        queries["cred.copy_size"] = FactQuery.typeSize("cred", policy)
        for ((key, symbol) in
            linkedMapOf(
                "init_task" to "init_task",
                "init_cred" to "init_cred",
                "empty_zero_page" to "empty_zero_page",
                "root_task_group" to "root_task_group",
                "selinux_enforcing" to "selinux_state",
                "selinux_blob_sizes" to "selinux_blob_sizes",
                "security_hook_heads" to "security_hook_heads",
                "slide_nfulnl_logger" to "nfulnl_logger",
                "slide_boot_id" to "sysctl_bootid")) queries["offset.$key"] =
            FactQuery.symbol(symbol, AddressSpace.TEXT_RELATIVE, policy)
        val directKeys = queries.keys.toList()
        val objectQuery = FactQuery.initializedObject("init_cred", "cred", policy)
        queries["cred.initialized"] = objectQuery
        val layoutQuery = FactQuery.structLayout("cred", policy)
        val symbolQuery = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, policy)
        val request =
            AnalysisRequest.of(*(queries.values + listOf(layoutQuery, symbolQuery)).toTypedArray())
        val boot = source(image)
        val outcome =
            PreparedAnalyzerTestSupport.analyze(
                request,
                listOf(TestSources.inputAndroidBoot(boot, BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                emptyList())
        val report = (outcome as ExtractionOutcome.Completed).report()
        val computed = linkedMapOf<String, String>()
        for (key in directKeys) {
            val fact = report.result(requireNotNull(queries[key]))
            check(fact.usable()) { "Unavailable direct fact: $key" }
            computed[key] = number(fact.candidates().single().value())
        }
        val objectFact = report.result(objectQuery)
        check(objectFact.usable())
        val cred = objectFact.candidates().single().value().value()
        val caps =
            listOf("cap_inheritable", "cap_permitted", "cap_effective", "cap_bset", "cap_ambient")
                .map { member(cred, it) }
        val nonzero = caps.dropWhile { bits((it.read() as MemberResult.Value).value()) == 0L }
        val capValue = bits((nonzero.first().read() as MemberResult.Value).value())
        val run = nonzero.takeWhile { bits((it.read() as MemberResult.Value).value()) == capValue }
        computed["cred.caps_offset"] = run.first().layout().byteOffset().toBits().toString()
        computed["cred.caps_count"] = run.size.toString()
        computed["cred.caps_value"] = capValue.toString()
        val refs = listOf("user", "user_ns", "ucounts", "group_info").map { member(cred, it) }
        for ((index, ref) in refs.withIndex()) {
            computed["cred.ref${index}_offset"] = ref.layout().byteOffset().toBits().toString()
            computed["cred.ref${index}_image"] =
                bits((ref.read() as MemberResult.Value).value()).toString()
        }
        computed["cred.ref_count"] = refs.size.toString()

        val missing = expected.keys - computed.keys
        val different = computed.filter { (key, value) -> expected[key] != value }
        assertTrue(different.isEmpty(), "Different production fields: $different")
        assertEquals(emptySet<String>(), missing, "Uncomputed production fields")
    }
}
