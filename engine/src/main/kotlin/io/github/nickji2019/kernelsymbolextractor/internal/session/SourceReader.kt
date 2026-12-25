package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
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
    override val size: Long,
    private val checkpoint: OperationCheckpoint,
    private val classifyAccessDenial: Boolean,
    private val readBlock: (Long, Int) -> ByteChunk?,
) : BoundedReader {
    override fun readFully(offset: Long, length: Int): ByteChunk = read(offset, length, classifyAccessDenial)

    /** Classifies a denial independently for direct access through a prepared owner. */
    fun readPreparedResource(offset: Long, length: Int): ByteChunk = read(offset, length, true)

    private fun read(offset: Long, length: Int, classifyDenial: Boolean): ByteChunk {
        checkpoint.check()
        if (length !in 1..ByteChunk.MAX_BYTES || offset < 0 || offset > size ||
            length.toLong() > size - offset) throw InputFailed(StableCode("input.invalid_range"))
        val block = try {
            readBlock(offset, length)
        } catch (fault: PreparedResourcesAccess.ReadFault) {
            checkpoint.check()
            when (fault.kind()) {
                PreparedResourcesAccess.ReadFaultKind.DENIED -> if (classifyDenial)
                    throw OptionalAccessDenied() else throw OptionalReadFailed()
                PreparedResourcesAccess.ReadFaultKind.READ -> throw OptionalReadFailed()
                PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT ->
                    throw InputFailed(StableCode("input.source_contract"))
                PreparedResourcesAccess.ReadFaultKind.RESOURCE -> throw ScratchResourceFailed()
                PreparedResourcesAccess.ReadFaultKind.CANCELLED -> {
                    Thread.currentThread().interrupt()
                    throw OperationStop(CancellationReason.CALLER_REQUEST)
                }
            }
        } catch (_: AccessDeniedException) {
            checkpoint.check()
            if (classifyDenial) throw OptionalAccessDenied()
            throw OptionalReadFailed()
        } catch (_: IOException) {
            checkpoint.check()
            throw OptionalReadFailed()
        } catch (_: SecurityException) {
            checkpoint.check()
            if (classifyDenial) throw OptionalAccessDenied()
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
        /** Wraps a lease owned by a longer-lived preparation owner. */
        fun fromLease(lease: ArtifactSource.ReadLease, checkpoint: OperationCheckpoint): SourceReader {
            val size = try { lease.size() } catch (_: Exception) {
                throw InputFailed(StableCode("input.source_contract"))
            }
            if (size < 0) throw InputFailed(StableCode("input.source_contract"))
            return SourceReader(size, checkpoint, false) { offset, length -> lease.readFully(offset, length) }
        }

        fun fromPrepared(borrow: PreparedResourcesAccess.CallBorrow, resource: KernelResource,
            checkpoint: OperationCheckpoint): SourceReader = SourceReader(resource.size(), checkpoint, true) {
                offset, length -> borrow.readFully(resource, offset, length)
            }

        fun fromPreparedElfCompanion(borrow: PreparedResourcesAccess.CallBorrow,
            table: ElfSymbolTable, sectionIndex: Int, size: Long,
            checkpoint: OperationCheckpoint): SourceReader = SourceReader(size, checkpoint, true) {
                offset, length -> borrow.readElfCompanion(table, sectionIndex, offset, length)
            }

        /** Opens several distinct roots without recursive calls and closes them in reverse order. */
        fun <T> useAll(sources: List<ArtifactSource>, checkpoint: OperationCheckpoint,
            operation: (List<SourceReader>) -> T): T {
            val leases = ArrayList<ArtifactSource.ReadLease>(sources.size)
            val readers = ArrayList<SourceReader>(sources.size)
            var primary: Throwable? = null
            try {
                for (source in sources) {
                    checkpoint.check()
                    val lease = try {
                        source.openRead()
                    } catch (_: AccessDeniedException) {
                        checkpoint.check()
                        throw OptionalOpenFailed()
                    } catch (_: IOException) {
                        checkpoint.check()
                        throw OptionalOpenFailed()
                    } catch (_: SecurityException) {
                        checkpoint.check()
                        throw InputFailed(StableCode("input.source_contract"))
                    } catch (_: Exception) {
                        checkpoint.check()
                        throw InputFailed(StableCode("input.source_contract"))
                    } ?: throw InputFailed(StableCode("input.source_contract"))
                    leases.add(lease)
                    checkpoint.check()
                    val size = try { lease.size() } catch (_: SecurityException) {
                        checkpoint.check()
                        throw InputFailed(StableCode("input.source_contract"))
                    } catch (_: Exception) {
                        checkpoint.check()
                        throw InputFailed(StableCode("input.source_contract"))
                    }
                    if (size < 0) throw InputFailed(StableCode("input.source_contract"))
                    readers.add(SourceReader(size, checkpoint, false) { offset, length ->
                        lease.readFully(offset, length)
                    })
                }
                return operation(readers.toList())
            } catch (failure: Throwable) {
                primary = failure
                throw failure
            } finally {
                var cleanupFailure: Throwable? = null
                var interrupted = Thread.interrupted()
                for (index in leases.indices.reversed()) {
                    try {
                        leases[index].close()
                    } catch (failure: Throwable) {
                        if (cleanupFailure == null) cleanupFailure = failure
                        else cleanupFailure.addSuppressed(failure)
                    } finally {
                        if (Thread.interrupted()) interrupted = true
                    }
                }
                if (interrupted) Thread.currentThread().interrupt()
                if (cleanupFailure != null) {
                    val cleanup = InputCleanupFailed(cleanupFailure)
                    if (primary != null) cleanup.addSuppressed(primary)
                    throw cleanup
                }
            }
        }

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
                return operation(SourceReader(size, checkpoint, classifyAccessDenial) { offset, length ->
                    lease.readFully(offset, length)
                })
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
