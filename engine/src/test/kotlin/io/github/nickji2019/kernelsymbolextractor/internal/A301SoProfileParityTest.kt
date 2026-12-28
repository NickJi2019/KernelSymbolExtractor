/*
 * Tests selected A301SO BTF and symbol facts against the boot image and public APIs.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.LegacySymbolOracle
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/** Real-input comparison with the A301SO 5.15.189 profile, not a support claim. */
internal class A301SoProfileParityTest {
    /** Verifies init-credential words decoded from BTF and symbols match the image. */
    @Test
    fun initCredWordsFromBtfAndSymbolMatchImage() {
        val text = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val image = Path.of(text!!)
        val source = fileSource(image)
        val fields =
            listOf(
                "cap_inheritable",
                "cap_permitted",
                "cap_effective",
                "cap_bset",
                "user",
                "user_ns",
                "group_info",
                "ucounts")
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val btfQueries =
            buildList<FactQuery<*>> {
                add(FactQuery.structLayout("cred", policy))
                add(FactQuery.typeSize("cred", policy))
                for (field in fields) add(FactQuery.memberOffset("cred", listOf(field), policy))
            }
        val material =
            (ExtractionCoordinator.convert(
                    TestSources.borrow(source), SourceKind.ANDROID_BOOT, BtfTarget.AARCH64_LE, StandardLimits.btf)
                    as BtfConversionOutcome.Completed)
                .material()
        val btf =
            (io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(btfQueries), BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed)
                .report()
        val symbolAddressQuery = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, policy)
        val symbols =
            (LegacySymbolOracle.symbols()
                    .extract(
                        AnalysisRequest.of(symbolAddressQuery), TestSources.symbolAndroidBoot(source))
                    as ExtractionOutcome.Completed)
                .report()
        val base =
            (symbols.result(symbolAddressQuery).candidates().single().value()
                    as FactValue.AddressValue)
                .value()
                .toBits()
        val sizeQuery = btfQueries.filterIsInstance<FactQuery.TypeSize>().single()
        val size =
            (btf.result(sizeQuery).candidates().single().value() as FactValue.OffsetValue)
                .value()
                .toBits()
        val offsets =
            fields.associateWith { field ->
                val query =
                    btfQueries.filterIsInstance<FactQuery.MemberOffset>().single {
                        it.memberPath() == listOf(field)
                    }
                (btf.result(query).candidates().single().value() as FactValue.OffsetValue)
                    .value()
                    .toBits()
            }
        val objectQuery = FactQuery.initializedObject("init_cred", "cred", policy)
        val layoutQuery = FactQuery.structLayout("cred", policy)
        val symbolQuery = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, policy)
        val request = AnalysisRequest.of(objectQuery, layoutQuery, symbolQuery)
        val btfFacts =
            (io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                    .extract(request, BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed)
                .report()
        val symbolFacts =
            (LegacySymbolOracle.symbols().extract(request, TestSources.symbolAndroidBoot(source))
                    as ExtractionOutcome.Completed)
                .report()
        val dependencies =
            (KernelExtractors.merge(request, listOf(btfFacts, symbolFacts))
                    as ExtractionOutcome.Completed)
                .report()
        val report =
            (KernelExtractors.staticData()
                    .extract(
                        request,
                        TestSources.staticBoot(
                            source, UInt64.fromBits(0), dependencies))
                    as ExtractionOutcome.Completed)
                .report()
        val expected =
            mapOf(
                "cap_inheritable" to 0L,
                "cap_permitted" to 2199023255551L,
                "cap_effective" to 2199023255551L,
                "cap_bset" to 2199023255551L,
                "user" to -274698454400L,
                "user_ns" to -274696707824L,
                "ucounts" to -274698453008L,
                "group_info" to -274698454232L)
        val candidate = report.result(objectQuery)
        val objectValue = candidate.candidates().single().value()
        assertTrue(candidate.usable())
        assertTrue(candidate.candidates().single().value() == objectValue)
        assertTrue(
            candidate.candidates().single().evidenceLevel() == VerificationLevel.SINGLE_SOURCE)
        for ((field, offset) in offsets) {
            val member = objectValue.value().members().single { it.layout().name() == field }
            val value =
                when (val read = (member.read() as MemberResult.Value).value()) {
                    is InitializedValue.PointerValue -> read.bits().toBits()
                    is InitializedValue.IntegerValue -> read.bits().toBits()
                    is InitializedValue.StructValue ->
                        ((read.members().single().read() as MemberResult.Value).value()
                                as InitializedValue.ArrayValue)
                            .elements()
                            .foldIndexed(0L) { index, acc, item ->
                                acc or
                                    ((item as InitializedValue.IntegerValue).bits().toBits() shl
                                        (index * 32))
                            }

                    else -> error("unexpected member value: $field")
                }
            assertTrue(
                value == expected.getValue(field),
                "$field expected=${expected[field]} actual=$value")
        }
    }

    /** Creates a file-backed artifact source for profile tests. */
    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            /** Returns the file source's byte length. */
            override fun size() = file.length()

            /** Reads the requested range from the file source. */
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

    /** Verifies direct A301SO profile facts match those extracted from the boot image. */
    @Test
    fun directA301soProfileFactsMatchBootImage() {
        val text = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val image = Path.of(text!!)
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(image).use { stream ->
            val block = ByteArray(1024 * 1024)
            while (true) {
                val count = stream.read(block)
                if (count < 0) break
                digest.update(block, 0, count)
            }
        }
        assertTrue(
            digest.digest().joinToString("") { "%02x".format(it) } ==
                "5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027",
            "KSE_TEST_BOOT_IMAGE must be the recorded A301SO boot.img")
        val btfExpected =
            linkedMapOf<String, Pair<ProbeSpec, Long>>(
                "task_struct.prio" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("prio")) to 124L),
                "task_struct.normal_prio" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("normal_prio")) to 132L),
                "task_struct.sched_task_group" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("sched_task_group")) to 1024L),
                "task_struct.pi_lock" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("pi_lock")) to 2180L),
                "task_struct.pi_waiters" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("pi_waiters")) to 2200L),
                "task_struct.pi_top_task" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("pi_top_task")) to 2216L),
                "task_struct.pi_blocked_on" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("pi_blocked_on")) to 2224L),
                "task_struct.pid" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("pid")) to 1496L),
                "task_struct.tgid" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("tgid")) to 1500L),
                "task_struct.atomic_flags" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("atomic_flags")) to 1432L),
                "task_struct.real_cred" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("real_cred")) to 1936L),
                "task_struct.cred" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("cred")) to 1944L),
                "task_struct.comm" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("comm")) to 1960L),
                "task_struct.tasks" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("tasks")) to 1232L),
                "task_struct.seccomp" to
                    (ProbeSpec.BtfMemberOffset("task_struct", listOf("seccomp")) to 2144L),
                "route.multicast_waiter.task_offset" to
                    (ProbeSpec.BtfMemberOffset("rt_mutex_waiter", listOf("task")) to 48L),
                "route.multicast_waiter.lock_offset" to
                    (ProbeSpec.BtfMemberOffset("rt_mutex_waiter", listOf("lock")) to 56L),
                "cred.copy_size" to (ProbeSpec.BtfTypeSize("cred") to 176L),
            )
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val btfQueries =
            btfExpected.values.map { (probe, _) ->
                when (val spec = probe) {
                    is ProbeSpec.BtfMemberOffset ->
                        FactQuery.memberOffset(spec.typeName(), spec.memberPath(), policy)
                    is ProbeSpec.BtfTypeSize -> FactQuery.typeSize(spec.typeName(), policy)
                    else -> error("Unexpected BTF probe: $spec")
                }
            }
        val converted =
            ExtractionCoordinator.convert(
                TestSources.borrow(fileSource(image)),
                SourceKind.ANDROID_BOOT,
                BtfTarget.AARCH64_LE,
                StandardLimits.btf)
        val material = (converted as BtfConversionOutcome.Completed).material()
        val btfReport =
            (io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(btfQueries), BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed)
                .report()

        val symbolExpected =
            linkedMapOf(
                "offset.init_task" to ("init_task" to 46_412_800L),
                "offset.init_cred" to ("init_cred" to 46_126_472L),
                "offset.empty_zero_page" to ("empty_zero_page" to 47_529_984L),
                "offset.root_task_group" to ("root_task_group" to 47_549_120L),
                "offset.selinux_enforcing" to ("selinux_state" to 47_885_704L),
                "offset.selinux_blob_sizes" to ("selinux_blob_sizes" to 35_027_656L),
                "offset.security_hook_heads" to ("security_hook_heads" to 35_018_304L),
                "offset.slide_nfulnl_logger" to ("nfulnl_logger" to 45_096_488L),
                "offset.slide_boot_id" to ("sysctl_bootid" to 47_999_001L),
            )
        val symbolQueries =
            symbolExpected.values.map { (name, _) ->
                FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE, policy)
            }
        val symbolReport =
            (LegacySymbolOracle.symbols()
                    .extract(
                        AnalysisRequest(symbolQueries), TestSources.symbolAndroidBoot(fileSource(image)))
                    as ExtractionOutcome.Completed)
                .report()

        val mismatches = ArrayList<String>()
        for ((key, pair) in btfExpected) {
            val query = btfQueries[btfExpected.keys.indexOf(key)]
            val actual = btfReport.result(query).candidates().firstOrNull()?.value()
            val number = actual?.value()?.toBits()
            println("A301SO_PROFILE_PARITY $key expected=${pair.second} actual=$number")
            if (number != pair.second) mismatches += key
        }
        for ((key, pair) in symbolExpected) {
            val query = symbolQueries[symbolExpected.keys.indexOf(key)]
            val actual = symbolReport.result(query).candidates().firstOrNull()?.value()
            val number = actual?.value()?.toBits()
            println("A301SO_PROFILE_PARITY $key expected=${pair.second} actual=$number")
            if (number != pair.second) mismatches += key
        }
        assertTrue(mismatches.isEmpty(), "A301SO profile differences: $mismatches")
    }

    /** Verifies the new JVM fact entry reads real A301SO BTF and symbol inputs. */
    @Test
    fun newJvmFactEntryReadsRealA301soBtfAndSymbol() {
        val text = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val image = Path.of(text!!)
        val material =
            (ExtractionCoordinator.convert(
                    TestSources.borrow(fileSource(image)),
                    SourceKind.ANDROID_BOOT,
                    BtfTarget.AARCH64_LE,
                    StandardLimits.btf) as BtfConversionOutcome.Completed)
                .material()
        val member =
            FactQuery.memberOffset(
                "task_struct", listOf("cred"), VerificationPolicy.RequireIndependentFamilies(1))
        val btfRequest = AnalysisRequest(listOf(member))
        val btf =
            (io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                    .extract(btfRequest, BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed)
                .report()
        assertEquals(1944L, btf.result(member).candidates().single().value().value().toBits())

        val symbol =
            FactQuery.symbol(
                "init_cred",
                AddressSpace.TEXT_RELATIVE,
                VerificationPolicy.RequireIndependentFamilies(1))
        val symbolRequest = AnalysisRequest(listOf(symbol))
        val symbols =
            (LegacySymbolOracle.symbols()
                    .extract(symbolRequest, TestSources.symbolAndroidBoot(fileSource(image)))
                    as ExtractionOutcome.Completed)
                .report()
        assertEquals(
            46_126_472L, symbols.result(symbol).candidates().single().value().value().toBits())
    }
}
