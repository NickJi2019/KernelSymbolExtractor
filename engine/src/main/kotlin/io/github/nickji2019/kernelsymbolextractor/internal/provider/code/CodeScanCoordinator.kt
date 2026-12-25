package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.io.IOException
import java.nio.ByteOrder

/** One caller-thread Code stream, with all emitted words provisional until return. */
internal object CodeScanCoordinator {
    private class DecoderFault(val stage: FailureStage, val detail: String) : RuntimeException()
    private class DecoderCleanupFault : RuntimeException()
    private class SinkFault : RuntimeException()
    private data object ReadCompleted

    fun scan(input: CodeInput?, range: CodeRange?, factory: Aarch64Decoder.Factory,
        sink: KernelRecordSink?): ExtractionOutcome<CodeScanSummary> =
        scanInternal(input, null, null, null, range, factory, sink)

    fun scanPrepared(image: Arm64Image?, textImageOffset: UInt64?, range: CodeRange?,
        factory: Aarch64Decoder.Factory, sink: KernelRecordSink?,
        borrow: PreparedResourcesAccess.CallBorrow): ExtractionOutcome<CodeScanSummary> =
        scanInternal(null, image, textImageOffset?.toBits(), borrow, range, factory, sink)

    private fun scanInternal(input: CodeInput?, preparedImage: Arm64Image?, preparedMapping: Long?,
        borrow: PreparedResourcesAccess.CallBorrow?, range: CodeRange?, factory: Aarch64Decoder.Factory,
        sink: KernelRecordSink?): ExtractionOutcome<CodeScanSummary> {
        if ((input == null && preparedImage == null) || range == null || sink == null)
            return rejected(RejectionStage.REQUEST_VALIDATION, "request.invalid", "code.null")
        val checkpoint = OperationCheckpoint()
        val boot = input is CodeInput.AndroidBoot || preparedImage?.origin()?.sourceKind() == SourceKind.ANDROID_BOOT
        val source = preparedImage?.origin()?.root() ?: when (input) {
            is CodeInput.Arm64Image -> input.source()
            is CodeInput.AndroidBoot -> input.source()
            null -> error("input or prepared image required")
        }
        val exactSource = if (preparedImage == null) ArtifactSource {
            val lease = source.openRead()
            object : ArtifactSource.ReadLease {
                override fun size(): Long = lease.size()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val block = lease.readFully(offset, length)
                    if (block == null || block.size() != length) throw IOException("short read")
                    return block
                }
                override fun close() = lease.close()
            }
        } else ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size(): Long = preparedImage.size()
                override fun readFully(offset: Long, length: Int): ByteChunk =
                    borrow!!.readFully(preparedImage, offset, length)
                override fun close() = Unit
            }
        }
        val mapping = preparedMapping ?: when (input) {
            is CodeInput.Arm64Image -> input.textImageOffset().toBits()
            is CodeInput.AndroidBoot -> input.textImageOffset().toBits()
            null -> error("prepared mapping required")
        }
        val kind = preparedImage?.origin()?.sourceKind() ?:
            if (boot) SourceKind.ANDROID_BOOT else SourceKind.ARM64_IMAGE
        val ref = KernelRecord.SourceRef(0, 0)
        var sourceSize: Long? = null
        var image: PreparedCodeImage? = null
        var started = false
        var records = 0L
        var words = 0L
        var recognized = 0L
        var other = 0L
        var undecoded = 0L
        fun emit(record: KernelRecord) {
            checkpoint.check()
            try { sink.accept(record) } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw OperationStop(CancellationReason.CALLER_REQUEST)
            } catch (interrupted: Exception) {
                if (interrupted is InterruptedException || Thread.currentThread().isInterrupted) {
                    Thread.currentThread().interrupt()
                    throw OperationStop(CancellationReason.CALLER_REQUEST)
                }
                throw SinkFault()
            }
            records = Math.addExact(records, 1)
        }
        fun end(state: SourceState, detail: String, format: DetectedFormat):
            ExtractionOutcome<CodeScanSummary> {
            if (!started) {
                emit(KernelRecord.ProviderBegin(0, ProviderKind.ARM64_DISASSEMBLY))
                emit(KernelRecord.SourceBegin(ref, kind))
                started = true
            }
            val ready = state == SourceState.READY
            val terminal = when (state) {
                SourceState.READY -> ProviderTerminalState.COMPLETED
                SourceState.SOURCE_CORRUPT, SourceState.TARGET_MISMATCH -> ProviderTerminalState.FAILED
                else -> ProviderTerminalState.NOT_APPLICABLE
            }
            val reason = StableCode(if (ready) "provider.completed" else detail)
            emit(KernelRecord.SourceEnd(ref, format, state,
                sourceSize?.let(UInt64::fromBits), if (ready) image!!.steps else emptyList(),
                reason))
            emit(KernelRecord.ProviderEnd(0, terminal, reason))
            checkpoint.check()
            val analysis = AnalysisSummary(BuildIdentityProvider.current(),
                listOf(ProviderSummary(ProviderKind.ARM64_DISASSEMBLY, terminal, reason)),
                mapOf(state to 1L), records, false)
            return ExtractionOutcome.Completed(CodeScanSummary(analysis, range, words,
                recognized, other, undecoded, ready && words == range.wordCount()))
        }
        return try {
            checkpoint.check()
            val result = try {
                SourceReader.use(exactSource, checkpoint, classifyAccessDenial = true) { reader ->
                    sourceSize = if (preparedImage != null) borrow!!.rootSourceSize(preparedImage) else reader.size
                    image = if (preparedImage != null) CodeImageAccess.prepare(preparedImage)
                        else CodeImageAccess.prepare(reader, boot)
                    val prepared = image!!
                    val mapped = CodeImageAccess.mappedOffset(prepared, mapping, range)
                        ?: return@use rejected(RejectionStage.INPUT_ACQUISITION,
                            "input.invalid", "code.mapping_out_of_range")
                    val opened = try { factory.open() } catch (_: Exception) {
                        throw DecoderFault(FailureStage.NATIVE_INTEGRITY, "code.decoder_contract")
                    }
                    if (opened is Aarch64Decoder.OpenResult.Failed)
                        throw openFault(opened.failure())
                    val decoder = (opened as Aarch64Decoder.OpenResult.Ready).decoder()
                    try {
                        emit(KernelRecord.ProviderBegin(0, ProviderKind.ARM64_DISASSEMBLY))
                        emit(KernelRecord.SourceBegin(ref, kind))
                        started = true
                        val length = range.byteLength()
                        var at = 0L
                        while (at < length) {
                            checkpoint.check()
                            val blockLength = minOf(16_384L, length - at).toInt()
                            val bytes = reader.readFully(prepared.payloadOffset + mapped + at,
                                blockLength).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
                            for (inside in 0 until blockLength step 4) {
                                checkpoint.check()
                                val pc = range.start().toBits() + at + inside
                                val offset = mapped + at + inside
                                val word = bytes.getInt(inside)
                                val step = try { decoder.decodeOne(word, pc) } catch (_: Exception) {
                                    throw DecoderFault(FailureStage.NATIVE_INTEGRITY,
                                        "code.decoder_contract")
                                }
                                if (step is Aarch64Decoder.Step.Failed)
                                    throw DecoderFault(FailureStage.NATIVE_INTEGRITY,
                                        "code.${step.failure().name.lowercase()}")
                                val projected = try { CodeDecoderProjection.project(word, pc,
                                    offset, step) } catch (_: RuntimeException) {
                                    throw DecoderFault(FailureStage.NATIVE_INTEGRITY,
                                        "code.decoder_contract")
                                }
                                emit(KernelRecord.CodeWord(ref, projected))
                                words++
                                when (projected.decode()) {
                                    is CodeWordRecord.Decode.Recognized -> recognized++
                                    is CodeWordRecord.Decode.Other -> other++
                                    is CodeWordRecord.Decode.Undecoded -> undecoded++
                                }
                            }
                            at += blockLength
                        }
                        ReadCompleted
                    } finally {
                        val closed = try { decoder.close() } catch (_: Exception) {
                            throw DecoderCleanupFault()
                        }
                        if (closed is Aarch64Decoder.CloseResult.Failed)
                            throw DecoderCleanupFault()
                    }
                }
            } catch (_: OptionalOpenFailed) {
                return end(SourceState.READ_FAILED, "input.open_failed", DetectedFormat.UNKNOWN)
            } catch (_: OptionalReadFailed) {
                checkpoint.check()
                return end(SourceState.READ_FAILED, "input.read_failed",
                    image?.format ?: DetectedFormat.UNKNOWN)
            } catch (_: OptionalAccessDenied) {
                checkpoint.check()
                return end(SourceState.DENIED, "input.denied",
                    image?.format ?: DetectedFormat.UNKNOWN)
            } catch (problem: CodeImageProblem) {
                return end(problem.state, problem.detail, problem.format)
            }
            if (result is ExtractionOutcome<*>) {
                @Suppress("UNCHECKED_CAST")
                return result as ExtractionOutcome<CodeScanSummary>
            }
            end(SourceState.READY, "provider.completed", image!!.format)
        } catch (stop: OperationStop) {
            ExtractionOutcome.Cancelled(stop.reason)
        } catch (cleanup: InputCleanupFailed) {
            if (cleanup.suppressed.any { it is DecoderCleanupFault })
                failed(FailureStage.CLEANUP, "code.decoder_cleanup_failed")
            else failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: DecoderCleanupFault) {
            failed(FailureStage.CLEANUP, "code.decoder_cleanup_failed")
        } catch (fault: DecoderFault) {
            failed(fault.stage, fault.detail)
        } catch (_: SinkFault) {
            failed(FailureStage.COORDINATION, "scan.sink_failed")
        } catch (_: InputFailed) {
            failed(FailureStage.COORDINATION, "input.source_contract")
        } catch (_: ScratchResourceFailed) {
            failed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (_: Exception) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.INTERNAL_INVARIANT, "code.scan_exception")
        }
    }

    private fun openFault(failure: Aarch64Decoder.Failure): DecoderFault = when (failure) {
        Aarch64Decoder.Failure.NATIVE_UNAVAILABLE ->
            DecoderFault(FailureStage.NATIVE_INITIALIZATION, "code.native_unavailable")
        Aarch64Decoder.Failure.VERSION_MISMATCH ->
            DecoderFault(FailureStage.NATIVE_INTEGRITY, "code.version_mismatch")
        Aarch64Decoder.Failure.OPEN_FAILED, Aarch64Decoder.Failure.OPTION_FAILED,
        Aarch64Decoder.Failure.ALLOCATION_FAILED ->
            DecoderFault(FailureStage.NATIVE_INITIALIZATION, "code.${failure.name.lowercase()}")
        else -> DecoderFault(FailureStage.NATIVE_INTEGRITY, "code.decoder_contract")
    }

    private fun rejected(stage: RejectionStage, code: String, detail: String) =
        ExtractionOutcome.Rejected<CodeScanSummary>(stage,
            ExtractionFailure(StableCode(code), StableCode(detail)))
    private fun failed(stage: FailureStage, detail: String) =
        ExtractionOutcome.Failed<CodeScanSummary>(stage,
            ExtractionFailure(StableCode("scan.failed"), StableCode(detail)))
}
