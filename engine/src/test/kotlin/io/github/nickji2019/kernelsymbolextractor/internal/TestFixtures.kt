/*
 * Provides shared Kotlin fixtures for requests, reports, sources, and binary inputs.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** Holds reusable test fixture builders for the Kotlin test suite. */
internal object TestFixtures {
    val producer =
        ExtractorBuildIdentity(
            DistributionKind.LOCAL,
            "io.github.nickji2019:kernel-symbol-extractor",
            "0.1.0-SNAPSHOT",
            null,
            SourceTreeState.DIRTY)

    /** Creates configured limits from the supplied provider-observation budget. */
    fun limits(
        maxProviderObservations: Long = 1_024L,
        maxFacts: Int = 64,
        maxProbesPerFact: Int = 16,
        maxRootArtifacts: Int = 8,
        maxArtifactBytes: Long = 1_048_576,
        maxTotalArtifactBytes: Long = 4_194_304,
        maxBtfNestingDepth: Int = 32,
        maxExpressionNodes: Int = 1_024,
        maxExpressionDepth: Int = 32,
        maxEvidenceDependencies: Int = 64,
        maxCandidatesPerFact: Int = 64,
        maxProviders: Int = 64,
        maxDiagnostics: Int = 256,
    ) =
        ExtractionLimits(
            maxFacts,
            maxProbesPerFact,
            maxRootArtifacts,
            UInt64.fromBits(maxArtifactBytes),
            UInt64.fromBits(maxTotalArtifactBytes),
            128,
            UInt64.fromBits(1_048_576),
            UInt64.fromBits(4_194_304),
            4_096,
            maxBtfNestingDepth,
            UInt64.fromBits(1_048_576),
            10_000,
            UInt64.fromBits(4_096),
            UInt64.fromBits(1_048_576),
            256,
            maxExpressionNodes,
            maxExpressionDepth,
            maxEvidenceDependencies,
            maxCandidatesPerFact,
            maxProviderObservations,
            maxProviders,
            maxDiagnostics,
            64,
            UInt64.fromBits(4_194_304))

    /** Creates a fact request with the supplied key, type, probe, and verification policy. */
    fun fact(
        key: String,
        type: FactValueType,
        probe: ProbeSpec,
        policy: VerificationPolicy = VerificationPolicy.RequireIndependentFamilies(1)
    ) = FactRequirement(key, type, true, listOf(probe), emptyList(), policy)

    /** Creates the standard member request used by tests. */
    fun memberRequest() =
        ExtractionRequestSet(
            listOf(
                fact(
                    "task_struct.cred",
                    FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                    ProbeSpec.BtfMemberOffset("foo", listOf("bar")))))

    /** Creates an instrumented source over bytes with open and close counters. */
    fun source(
        bytes: ByteArray,
        opens: AtomicInteger = AtomicInteger(),
        closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()
    ): ArtifactSource = ArtifactSource {
        opens.incrementAndGet()
        object : ArtifactSource.ReadLease {
            /** Returns the fixture source's byte length. */
            override fun size() = bytes.size.toLong()

            /** Reads the requested fixture source range. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads.incrementAndGet()
                return ModelSupport.copyBytes(
                    ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                        .asReadOnlyBuffer())
            }

            /** Closes the fixture source and updates its close counter. */
            override fun close() {
                closes.incrementAndGet()
            }
        }
    }

    /** Wraps raw bytes in a boot image fixture. */
    fun boot(raw: ByteArray): ByteArray =
        ByteArray(4096 + raw.size).also {
            "ANDROID!".toByteArray().copyInto(it, 0)
            ByteBuffer.wrap(it)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, raw.size)
                .putInt(20, 1580)
                .putInt(40, 4)
            raw.copyInto(it, 4096)
        }

    /** Builds a kernel image fixture with an optional BTF payload. */
    fun image(btf: ByteArray?): ByteArray {
        val raw = ByteArray(128 + (btf?.size ?: 0))
        "ARMd".toByteArray().copyInto(raw, 56)
        btf?.copyInto(raw, 128)
        return raw
    }

    /** Builds BTF bytes with optional bitfield encoding. */
    fun btf(bitfield: Boolean = false, duplicate: Boolean = false): ByteArray {
        val types = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        types.putInt(1).putInt(1 shl 24).putInt(4).putInt(0)
        types.putInt(5).putInt((4 shl 24) or (if (bitfield) Int.MIN_VALUE else 0) or 1).putInt(16)
        types.putInt(9).putInt(1).putInt(if (bitfield) (3 shl 24) or 32 else 32)
        types.putInt(13).putInt((6 shl 24) or 1).putInt(4)
        types.putInt(19).putInt(7)
        if (duplicate) {
            types.putInt(5).putInt((4 shl 24) or 1).putInt(16)
            types.putInt(9).putInt(1).putInt(64)
        }
        val typeBytes = types.array().copyOf(types.position())
        val strings =
            byteArrayOf(0) + "int\u0000foo\u0000bar\u0000enumx\u0000value\u0000".toByteArray()
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putShort(0xeb9f.toShort()).put(1).put(0)
        header
            .putInt(24)
            .putInt(0)
            .putInt(typeBytes.size)
            .putInt(typeBytes.size)
            .putInt(strings.size)
        return header.array() + typeBytes + strings
    }

    /** Builds an enum64 BTF fixture with the requested byte order and signedness. */
    fun enum64Btf(
        raw: Long,
        signed: Boolean,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN
    ): ByteArray {
        val types = ByteBuffer.allocate(24).order(order)
        types.putInt(1).putInt((19 shl 24) or 1 or (if (signed) Int.MIN_VALUE else 0)).putInt(8)
        types.putInt(7).putInt(raw.toInt()).putInt((raw ushr 32).toInt())
        val strings = byteArrayOf(0) + "enumx\u0000value\u0000".toByteArray()
        val header = ByteBuffer.allocate(24).order(order)
        header.putShort(0xeb9f.toShort()).put(1).put(0)
        header.putInt(24).putInt(0).putInt(24).putInt(24).putInt(strings.size)
        return header.array() + types.array() + strings
    }
}
