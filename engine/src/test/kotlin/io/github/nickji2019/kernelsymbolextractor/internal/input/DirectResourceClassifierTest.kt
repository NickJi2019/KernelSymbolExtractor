package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolTextRecordSyntax
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class DirectResourceClassifierTest {
    @Test
    fun btfEnvelopeSeparatesUnsupportedCorruptTargetAndReady() {
        assertEquals(SourceState.EMPTY, classify(ByteArray(0), SourceKind.RAW_BTF).state)
        assertEquals("input.format_unsupported", classify(byteArrayOf(1), SourceKind.RAW_BTF).code)
        assertEquals("input.format_unsupported", classify(byteArrayOf(1, 2), SourceKind.RAW_BTF).code)
        assertEquals(
            "btf.malformed", classify(
                byteArrayOf(0x9f.toByte(), 0xeb.toByte()),
                SourceKind.RAW_BTF
            ).code
        )

        val unsupported = btf(version = 2)
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            classify(unsupported, SourceKind.RAW_BTF).state
        )
        assertEquals("btf.kind_unsupported", classify(unsupported, SourceKind.RAW_BTF).code)

        val malformedRange = btf(typeOffset = 0xfffffff0.toInt(), typeLength = 16)
        assertEquals(
            SourceState.BTF_CORRUPT,
            classify(malformedRange, SourceKind.RAW_BTF).state
        )
        assertEquals(
            SourceState.BTF_CORRUPT,
            classify(btf(typeLength = 2), SourceKind.RAW_BTF).state
        )
        assertEquals(
            SourceState.BTF_CORRUPT,
            classify(btf(stringLength = 2, firstStringByte = 1), SourceKind.RAW_BTF).state
        )

        val bigEndian = btf(bigEndian = true)
        val targetMismatch = classify(bigEndian, SourceKind.RAW_BTF, target = BtfTarget.AARCH64_LE)
        assertEquals(SourceState.TARGET_MISMATCH, targetMismatch.state)
        assertEquals("btf.target_mismatch", targetMismatch.code)
        val ready = classify(bigEndian, SourceKind.SYSFS_BTF_VMLINUX, target = BtfTarget.AARCH64_BE)
        assertEquals(SourceState.READY, ready.state)
        assertEquals(Endianness.BIG, ready.endianness)
        assertEquals(bigEndian.size.toLong(), ready.resourceSize)
    }

    @Test
    fun btfExtendedHeaderUsesHeaderRelativeOffsetsAndBoundsTrailingBytes() {
        val extended = btf(
            headerLength = 28, typeLength = 4, stringOffset = 4,
            stringLength = 2, trailingBytes = 9
        )
        val result = classify(extended, SourceKind.RAW_BTF)
        assertEquals(SourceState.READY, result.state)
        assertEquals(34L, result.resourceSize)
    }

    @Test
    fun textClassifierStopsAtFirstValidRecordAndPreservesStrictLines() {
        assertEquals(
            SourceState.SYMBOL_ABSENT,
            classify(" \t\n\r\n".toByteArray(), SourceKind.SYSTEM_MAP).state
        )
        assertEquals("symbol.no_table", classify(" \t\n".toByteArray(), SourceKind.PROC_KALLSYMS).code)
        assertEquals(
            SourceState.READY, classify(
                "\tffffffffffffffff X _text\r\n".toByteArray(),
                SourceKind.SYSTEM_MAP
            ).state
        )
        assertEquals(
            SourceState.READY, classify(
                "0 t name [x]".toByteArray(),
                SourceKind.PROC_KALLSYMS
            ).state
        )
        assertEquals(
            SourceState.SOURCE_CORRUPT, classify(
                "0 T name [x]\n".toByteArray(),
                SourceKind.SYSTEM_MAP
            ).state
        )
        assertEquals(
            "symbol.text_malformed", classify(
                "0 T bad\u00a0name\n".toByteArray(),
                SourceKind.SYSTEM_MAP
            ).code
        )
        assertEquals(
            "symbol.text_malformed", classify(
                "0\u00a0T name\n".toByteArray(),
                SourceKind.SYSTEM_MAP
            ).code
        )
        assertEquals(
            SourceState.SOURCE_CORRUPT, classify(
                "bad first\n0 T later\n".toByteArray(),
                SourceKind.SYSTEM_MAP
            ).state
        )

        val validThenInvalidUtf8 = byteArrayOf(0x30, 0x20, 0x54, 0x20, 0x6e, 0x0a, 0xc3.toByte())
        assertEquals(SourceState.READY, classify(validThenInvalidUtf8, SourceKind.SYSTEM_MAP).state)
        val invalidUtf8BeforeValid = byteArrayOf(0xc3.toByte(), 0x0a, 0x30, 0x20, 0x54, 0x20, 0x6e)
        assertEquals(
            "symbol.text_malformed",
            classify(invalidUtf8BeforeValid, SourceKind.SYSTEM_MAP).code
        )
    }

    @Test
    fun lineRepresentabilityChecksOnlyDataBytesAndWinsBeforeNextRead() {
        val validLine = "10 T _text".toByteArray()
        assertEquals(
            SourceState.READY, classify(
                validLine + byteArrayOf(10), SourceKind.SYSTEM_MAP,
                maxLineBytes = validLine.size
            ).state
        )
        assertEquals(
            SourceState.READY, classify(
                validLine, SourceKind.SYSTEM_MAP,
                maxLineBytes = validLine.size
            ).state
        )
        val tooLong = validLine + byteArrayOf('x'.code.toByte(), 10)
        val limit = classify(tooLong, SourceKind.SYSTEM_MAP, maxLineBytes = validLine.size)
        assertEquals(SourceState.LIMIT_EXCEEDED, limit.state)
        assertEquals("symbol.line_unrepresentable", limit.code)
    }

    @Test
    fun exactWindowLimitPerformsNextReadBeforeLimitAndLongLinesRetainBoundedState() {
        val exactLimit = 65_536
        val nameLength = exactLimit - "0 T ".length
        val eofLine = ("0 T " + "n".repeat(nameLength)).toByteArray()
        assertEquals(exactLimit, eofLine.size)
        assertEquals(
            SourceState.READY, classify(
                eofLine, SourceKind.SYSTEM_MAP,
                maxLineBytes = exactLimit
            ).state
        )

        val reads = AtomicInteger()
        val readFailure = object : ArtifactSource.ReadLease {
            override fun size() = exactLimit + 1L
            override fun readFully(offset: Long, length: Int): ByteChunk {
                reads.incrementAndGet()
                if (offset != 0L) throw IOException("next window")
                return ByteChunk.copyOf(ByteBuffer.wrap(ByteArray(length) { 32 }).asReadOnlyBuffer())
            }

            override fun close() {}
        }
        assertThrows(io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalReadFailed::class.java) {
            DirectResourceClassifier.classify(
                SourceReader.fromLease(readFailure, OperationCheckpoint()),
                SourceKind.SYSTEM_MAP, null, AddressSpace.STATIC_VIRTUAL, OperationCheckpoint(), exactLimit
            )
        }
        assertEquals(2, reads.get())

        val parser = SymbolTextRecordSyntax.StreamingParser(SourceKind.SYSTEM_MAP)
        "0 T ".forEach { parser.offer(it.code) }
        repeat(1_000_000) { parser.offer('n'.code) }
        assertEquals(SymbolTextRecordSyntax.StreamLine.VALID, parser.finish())
        assertTrue(
            parser.retainedProbeStorageBytesForTest() <= 32,
            "probe token storage must stay constant for a million-byte name"
        )
    }

    @Test
    fun utf8AndCrLfSequencesMayCrossTheSixtyFourKiBWindow() {
        val prefix = "0 T ".toByteArray()
        val beforeBoundary = ByteArray(65_535 - prefix.size) { 'n'.code.toByte() }
        val utf8Record = prefix + beforeBoundary + "é\n".toByteArray(Charsets.UTF_8)
        assertEquals(SourceState.READY, classify(utf8Record, SourceKind.SYSTEM_MAP).state)

        val crlfRecord = prefix + beforeBoundary + byteArrayOf(13, 10)
        assertEquals(SourceState.READY, classify(crlfRecord, SourceKind.SYSTEM_MAP).state)
    }

    @Test
    fun sparseLongBlankAndNameSourcesUseOnlyBoundedReadWindows() {
        val blankLength = 1_000_000L
        val nameLength = 1_000_000L
        val prefix = "0 T ".toByteArray()
        val recordLength = prefix.size + nameLength + 1L
        val totalSize = blankLength + 1L + recordLength
        val readCalls = AtomicInteger()
        var largestRead = 0
        val lease = object : ArtifactSource.ReadLease {
            override fun size() = totalSize
            override fun readFully(offset: Long, length: Int): ByteChunk {
                readCalls.incrementAndGet()
                largestRead = maxOf(largestRead, length)
                val bytes = ByteArray(length)
                for (index in bytes.indices) {
                    val absolute = offset + index
                    bytes[index] = when {
                        absolute < blankLength -> 32
                        absolute == blankLength -> 10
                        absolute < blankLength + 1 + prefix.size -> prefix[(absolute - blankLength - 1).toInt()]
                        absolute < totalSize - 1 -> 'n'.code.toByte()
                        else -> 10
                    }
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            override fun close() {}
        }
        val result = DirectResourceClassifier.classify(
            SourceReader.fromLease(lease, OperationCheckpoint()),
            SourceKind.SYSTEM_MAP, null, AddressSpace.STATIC_VIRTUAL, OperationCheckpoint()
        )
        assertEquals(SourceState.READY, result.state)
        assertTrue(readCalls.get() > 20)
        assertTrue(largestRead <= 65_536)
    }

    @Test
    fun directPreparationMapsReadAndCloseFailuresAndTransfersOnlyReadyOwner() {
        val size = 65_537L
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val failingSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    reads.incrementAndGet()
                    if (offset > 0) throw IOException("later read")
                    return ByteChunk.copyOf(
                        ByteBuffer.allocate(length).put(ByteArray(length) { 32 })
                            .flip().asReadOnlyBuffer()
                    )
                }

                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val failed = EngineBridge.prepareResources(
            KernelSource.systemMap(failingSource),
            ScratchImageFaults.NONE, DirectResourceFaults.NONE
        ) as PreparationOutcome.Failed
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.read_failed", failed.failure().code().value())
        assertEquals(2, reads.get())
        assertEquals(1, closes.get())

        val successReads = AtomicInteger()
        val successCloses = AtomicInteger()
        val successSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    successReads.incrementAndGet()
                    val bytes = ByteArray(length) { 32 }
                    if (offset == 0L) "0 T symbol\n".toByteArray().copyInto(bytes)
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                override fun close() {
                    successCloses.incrementAndGet()
                }
            }
        }
        val ready = EngineBridge.prepareResources(
            KernelSource.systemMap(successSource),
            ScratchImageFaults.NONE, DirectResourceFaults.NONE
        ) as PreparationOutcome.Ready
        assertEquals(1, successReads.get())
        assertEquals(0, successCloses.get())
        assertEquals(1, ready.resources().resources().size)
        ready.resources().close()
        assertEquals(1, successCloses.get())
    }

    @Test
    fun allocationFaultsAtClassifierResourceAndImmutableListBoundariesCloseRoot() {
        val faults = listOf(
            object : DirectResourceFaults {
                override fun beforeStreamingParserInitialization() {
                    throw OutOfMemoryError("parser initialization")
                }
            } to ("0 T " + "n".repeat(300) + "\n"),
            object : DirectResourceFaults {
                override fun beforeResourceConstruction() {
                    throw OutOfMemoryError("resource")
                }
            } to "0 T name\n",
            object : DirectResourceFaults {
                override fun beforeImmutableListConstruction() {
                    throw OutOfMemoryError("immutable list")
                }
            } to "0 T name\n",
        )
        for ((fault, content) in faults) {
            val closes = AtomicInteger()
            val input = content.toByteArray()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = input.size.toLong()
                    override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                        ByteBuffer.wrap(input, offset.toInt(), length).slice().asReadOnlyBuffer()
                    )

                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val outcome = EngineBridge.prepareResources(
                KernelSource.systemMap(source),
                ScratchImageFaults.NONE, fault
            )
            val failed = assertInstanceOf(PreparationOutcome.Failed::class.java, outcome)
            assertEquals(FailureStage.RESOURCE, failed.stage())
            assertEquals("resource.allocation_failed", failed.failure().code().value())
            assertEquals(1, closes.get())
        }
    }

    @Test
    fun interruptedAllocationFailureCancelsUnlessRootCleanupFails() {
        for (cleanupFails in listOf(false, true)) {
            Thread.interrupted()
            val closes = AtomicInteger()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = 9L
                    override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                        ByteBuffer.wrap("0 T name\n".toByteArray(), offset.toInt(), length)
                            .slice().asReadOnlyBuffer()
                    )

                    override fun close() {
                        closes.incrementAndGet()
                        if (cleanupFails) throw IOException("close")
                    }
                }
            }
            val interruptingAllocation = object : DirectResourceFaults {
                override fun beforeStreamingParserInitialization() {
                    Thread.currentThread().interrupt()
                    throw OutOfMemoryError("allocation")
                }
            }
            try {
                val outcome = EngineBridge.prepareResources(
                    KernelSource.systemMap(source),
                    ScratchImageFaults.NONE, interruptingAllocation
                )
                if (cleanupFails) {
                    val failed = assertInstanceOf(PreparationOutcome.Failed::class.java, outcome)
                    assertEquals(FailureStage.CLEANUP, failed.stage())
                    assertEquals("resource.cleanup_failed", failed.failure().code().value())
                } else {
                    val cancelled = assertInstanceOf(PreparationOutcome.Cancelled::class.java, outcome)
                    assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason())
                }
                assertEquals(1, closes.get())
                assertTrue(Thread.currentThread().isInterrupted)
            } finally {
                Thread.interrupted()
            }
        }
    }

    @Test
    fun exactThresholdThenReadFailureWinsOverLineLimit() {
        val threshold = 65_536
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = threshold + 1L
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (offset != 0L) throw IOException("next-window failure")
                    return ByteChunk.copyOf(ByteBuffer.wrap(ByteArray(length) { 32 }).asReadOnlyBuffer())
                }

                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val outcome = EngineBridge.prepareResources(
            KernelSource.systemMap(source),
            ScratchImageFaults.NONE, DirectResourceFaults.NONE
        )
        val failed = assertInstanceOf(PreparationOutcome.Failed::class.java, outcome)
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.read_failed", failed.failure().code().value())
        assertEquals(1, closes.get())
    }

    private fun classify(
        bytes: ByteArray, kind: SourceKind, target: BtfTarget = BtfTarget.AARCH64_LE,
        maxLineBytes: Int = Int.MAX_VALUE
    ): DirectResourceClassification {
        val lease = object : ArtifactSource.ReadLease {
            override fun size() = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
            )

            override fun close() {}
        }
        return try {
            DirectResourceClassifier.classify(
                SourceReader.fromLease(lease, OperationCheckpoint()), kind,
                if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX) target else null,
                if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX) null
                else AddressSpace.STATIC_VIRTUAL, OperationCheckpoint(), maxLineBytes
            )
        } finally {
            lease.close()
        }
    }

    private fun btf(
        bigEndian: Boolean = false, version: Int = 1, headerLength: Int = 24,
        typeOffset: Int = 0, typeLength: Int = 0, stringOffset: Int = 0,
        stringLength: Int = 1, firstStringByte: Int = 0, trailingBytes: Int = 0
    ): ByteArray {
        val buffer = ByteBuffer.allocate(
            headerLength + maxOf(
                typeOffset + typeLength,
                stringOffset + stringLength
            ) + trailingBytes
        ).order(
            if (bigEndian)
                ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        )
        buffer.put(0, if (bigEndian) 0xeb.toByte() else 0x9f.toByte())
        buffer.put(1, if (bigEndian) 0x9f.toByte() else 0xeb.toByte())
        buffer.put(2, version.toByte()); buffer.put(3, 0)
        buffer.putInt(4, headerLength); buffer.putInt(8, typeOffset); buffer.putInt(12, typeLength)
        buffer.putInt(16, stringOffset); buffer.putInt(20, stringLength)
        if (stringLength > 0) {
            buffer.put(headerLength + stringOffset, firstStringByte.toByte())
            buffer.put(headerLength + stringOffset + stringLength - 1, 0)
        }
        return buffer.array()
    }
}
