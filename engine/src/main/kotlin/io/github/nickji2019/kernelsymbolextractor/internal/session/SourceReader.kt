package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import java.io.IOException
import java.nio.file.AccessDeniedException

internal class OperationStop(val reason: CancellationReason) : RuntimeException()
internal class InputFailed(val detail: StableCode) : RuntimeException()
internal class InputCleanupFailed(cause: Throwable) : RuntimeException(cause)
internal class OptionalOpenFailed : RuntimeException()
internal class OptionalReadFailed : RuntimeException()
internal class OptionalAccessDenied : RuntimeException()

/** The caller thread owns the whole operation; no timer or worker survives return. */
internal class OperationCheckpoint {
    fun check() {
        if (Thread.currentThread().isInterrupted) throw OperationStop(CancellationReason.CALLER_REQUEST)
    }
}

internal interface BoundedReader {
    val size: Long
    fun readFully(offset: Long, length: Int): ByteChunk
}

/** Read-only, synchronous borrow of a prepared material node; it has no close or retain operation. */
internal class MaterialView(
    val reader: BoundedReader?,
    val sourceKind: SourceKind,
    val rootFormat: DetectedFormat,
    val sourceSize: Long,
    val steps: List<ArtifactConversionStep>,
    val declaredImageSize: Long? = null,
    val endianness: Endianness? = null,
    val terminal: SourceState = SourceState.READY,
    val reason: String = "provider.completed",
)

/** Acquires one source lease and closes it before conversion returns. */
internal class SourceReader private constructor(
    private val lease: ArtifactSource.ReadLease,
    override val size: Long,
    private val checkpoint: OperationCheckpoint,
    private val classifyAccessDenial: Boolean,
) : BoundedReader {
    override fun readFully(offset: Long, length: Int): ByteChunk {
        checkpoint.check()
        if (length !in 1..ByteChunk.MAX_BYTES || offset < 0 || offset > size ||
            length.toLong() > size - offset) throw InputFailed(StableCode("input.invalid_range"))
        val block = try {
            lease.readFully(offset, length)
        } catch (_: AccessDeniedException) {
            checkpoint.check()
            if (classifyAccessDenial) throw OptionalAccessDenied()
            throw OptionalReadFailed()
        } catch (_: IOException) {
            checkpoint.check()
            throw OptionalReadFailed()
        } catch (_: SecurityException) {
            checkpoint.check()
            if (classifyAccessDenial) throw OptionalAccessDenied()
            throw InputFailed(StableCode("input.source_contract"))
        } catch (_: Exception) {
            checkpoint.check()
            throw InputFailed(StableCode("input.source_contract"))
        }
        checkpoint.check()
        if (block == null || block.size() != length)
            throw InputFailed(StableCode("input.source_contract"))
        return block
    }

    companion object {
        fun <T> use(source: ArtifactSource, checkpoint: OperationCheckpoint,
            classifyAccessDenial: Boolean = false,
            cleanupFailureDominates: Boolean = false,
            operation: (SourceReader) -> T): T {
            checkpoint.check()
            val lease = try {
                source.openRead()
            } catch (_: AccessDeniedException) {
                checkpoint.check()
                if (classifyAccessDenial) throw OptionalAccessDenied()
                throw OptionalOpenFailed()
            } catch (_: IOException) {
                checkpoint.check()
                throw OptionalOpenFailed()
            } catch (_: SecurityException) {
                checkpoint.check()
                if (classifyAccessDenial) throw OptionalAccessDenied()
                throw InputFailed(StableCode("input.source_contract"))
            } catch (_: Exception) {
                checkpoint.check()
                throw InputFailed(StableCode("input.source_contract"))
            } ?: throw InputFailed(StableCode("input.source_contract"))
            var primary: Throwable? = null
            try {
                checkpoint.check()
                val size = try { lease.size() } catch (_: SecurityException) {
                    checkpoint.check()
                    if (classifyAccessDenial) throw OptionalAccessDenied()
                    throw InputFailed(StableCode("input.source_contract"))
                } catch (_: Exception) {
                    checkpoint.check()
                    throw InputFailed(StableCode("input.source_contract"))
                }
                if (size < 0) throw InputFailed(StableCode("input.source_contract"))
                return operation(SourceReader(lease, size, checkpoint, classifyAccessDenial))
            } catch (error: Throwable) {
                primary = error
                throw error
            } finally {
                val interrupted = Thread.interrupted()
                try {
                    lease.close()
                } catch (failure: Throwable) {
                    if (cleanupFailureDominates) {
                        val cleanup = InputCleanupFailed(failure)
                        if (primary != null) cleanup.addSuppressed(primary)
                        throw cleanup
                    }
                    if (failure is Error) {
                        if (primary != null) failure.addSuppressed(primary)
                        throw failure
                    }
                    if (primary is Error) primary.addSuppressed(failure)
                    else {
                        val cleanup = InputCleanupFailed(failure)
                        if (primary != null) cleanup.addSuppressed(primary)
                        throw cleanup
                    }
                } finally {
                    if (interrupted) Thread.currentThread().interrupt()
                }
            }
        }
    }
}
