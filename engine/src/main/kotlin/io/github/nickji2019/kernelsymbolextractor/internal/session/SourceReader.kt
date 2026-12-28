/*
 * Reads bytes from prepared kernel resources through bounded, cancellation-aware leases and maps
 * source failures to stable analysis outcomes.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource

import java.nio.ByteBuffer
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import java.io.IOException
import java.nio.file.AccessDeniedException

/** Signals that the current operation was stopped at a cancellation checkpoint. */
internal class OperationStop(val reason: CancellationReason) : RuntimeException()

/** Carries a stable failure code for a required input that could not be read. */
internal class InputFailed(val detail: StableCode) : RuntimeException()

/** Marks a cleanup failure that takes precedence over an earlier input failure. */
internal class InputCleanupFailed(cause: Throwable) : RuntimeException(cause)

/**
 * Marks failure to open an optional artifact whose absence or unavailability is handled separately
 * from required input failure.
 */
internal class OptionalOpenFailed : RuntimeException()

/**
 * Marks failure while reading an optional artifact without conflating it with required input
 * failure.
 */
internal class OptionalReadFailed : RuntimeException()

/**
 * Marks denied access to an optional artifact when callers need to classify permission failures
 * distinctly.
 */
internal class OptionalAccessDenied : RuntimeException()

/** Checks the executing thread; the invocation owner propagates cancellation and joins workers. */
internal class OperationCheckpoint {
    /** Checks whether the operation has been cancelled and stops it at the next checkpoint. */
    fun check() {
        if (Thread.currentThread().isInterrupted)
            throw OperationStop(CancellationReason.CALLER_REQUEST)
    }
}

/** Defines a byte reader whose reads are limited to a declared source range. */
internal interface BoundedReader {
    val size: Long

    /** Reads exactly the requested byte range or reports a source contract or access failure. */
    fun readFully(offset: Long, length: Int): ByteBuffer

    /** Fills caller-selected storage; implementations with positional I/O avoid intermediate blocks. */
    fun readInto(offset: Long, destination: ByteBuffer) {
        var at = offset
        while (destination.hasRemaining()) {
            val count = minOf(destination.remaining(), KernelResource.MAX_READ_BYTES)
            destination.put(readFully(at, count).duplicate())
            at = Math.addExact(at, count.toLong())
        }
    }

    /** Independent bytes for a result that may outlive this reader and its source. */
    fun snapshot(offset: Long, length: Int): ByteBuffer {
        if (length !in 1..KernelResource.MAX_READ_BYTES) throw InputFailed(StableCode("input.invalid_range"))
        val result = ByteBuffer.allocate(length)
        readInto(offset, result)
        return result.flip().asReadOnlyBuffer()
    }
}

/**
 * Read-only, synchronous borrow of a prepared material node; it has no close or retain operation.
 */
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
internal class SourceReader
private constructor(
    override val size: Long,
    private val checkpoint: OperationCheckpoint,
    private val classifyAccessDenial: Boolean,
    private val readTarget: ((Long, ByteBuffer) -> Unit)? = null,
    private val readBlock: (Long, Int) -> ByteBuffer?,
) : BoundedReader {
    /** Reads the requested range from this resource-backed reader while enforcing its bounds. */
    override fun readFully(offset: Long, length: Int): ByteBuffer =
        read(offset, length, classifyAccessDenial)

    /** Classifies a denial independently for direct access through a prepared owner. */
    fun readPreparedResource(offset: Long, length: Int): ByteBuffer = read(offset, length, true)

    /**
     * Performs the underlying bounded read and optionally classifies access denial for the caller.
     */
    override fun readInto(offset: Long, destination: ByteBuffer) = fill(offset, destination, classifyAccessDenial)

    fun readPreparedInto(offset: Long, destination: ByteBuffer) = fill(offset, destination, true)

    private fun fill(offset: Long, destination: ByteBuffer, classifyDenial: Boolean) {
        var at = offset
        while (destination.hasRemaining()) {
            val count = minOf(destination.remaining(), KernelResource.MAX_READ_BYTES)
            val part = destination.slice().apply { limit(count) }
            read(at, count, classifyDenial, part)
            destination.position(destination.position() + count)
            at = Math.addExact(at, count.toLong())
        }
    }

    private fun read(offset: Long, length: Int, classifyDenial: Boolean, target: ByteBuffer? = null): ByteBuffer {
        checkpoint.check()
        if (length !in 1..KernelResource.MAX_READ_BYTES ||
            offset < 0 ||
            offset > size ||
            length.toLong() > size - offset)
            throw InputFailed(StableCode("input.invalid_range"))
        val block =
            try {
                if (target == null) readBlock(offset, length)
                else {
                    if (readTarget != null) readTarget.invoke(offset, target)
                    else {
                        val block = readBlock(offset, length)
                        if (block == null || block.remaining() != length)
                            throw InputFailed(StableCode("input.source_contract"))
                        target.put(block.duplicate())
                    }
                    if (target.hasRemaining()) throw InputFailed(StableCode("input.source_contract"))
                    target // The fill caller ignores the return; no result view escapes.
                }
            } catch (fault: PreparedResourcesAccess.ReadFault) {
                checkpoint.check()
                when (fault.kind()) {
                    PreparedResourcesAccess.ReadFaultKind.DENIED ->
                        if (classifyDenial) throw OptionalAccessDenied()
                        else throw OptionalReadFailed()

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
        if (block == null || (target == null && block.remaining() != length))
            throw InputFailed(StableCode("input.source_contract"))
        return block
    }

    companion object {
        /** Wraps a lease owned by a longer-lived preparation owner. */
        fun fromLease(
            lease: ArtifactSource.ReadLease,
            checkpoint: OperationCheckpoint
        ): SourceReader {
            val size =
                try {
                    lease.size()
                } catch (_: Exception) {
                    throw InputFailed(StableCode("input.source_contract"))
                }
            if (size < 0) throw InputFailed(StableCode("input.source_contract"))
            return SourceReader(size, checkpoint, false, { at, dst -> lease.readInto(at, dst) }) { offset, length ->
                lease.readFully(offset, length)
            }
        }

        /**
         * Creates a reader for a prepared kernel resource using the supplied call borrow and
         * cancellation checkpoint.
         */
        fun fromPrepared(
            borrow: PreparedResourcesAccess.CallBorrow,
            resource: KernelResource,
            checkpoint: OperationCheckpoint
        ): SourceReader =
            SourceReader(resource.size(), checkpoint, true, { at, dst -> borrow.readInto(resource, at, dst) }) { offset, length ->
                borrow.readFully(resource, offset, length)
            }

        /**
         * Creates a reader for one ELF symbol-table companion section while retaining the
         * prepared-resource borrow.
         */
        fun fromPreparedElfCompanion(
            borrow: PreparedResourcesAccess.CallBorrow,
            table: ElfSymbolTable,
            sectionIndex: Int,
            size: Long,
            checkpoint: OperationCheckpoint
        ): SourceReader =
            SourceReader(size, checkpoint, true, { at, dst -> borrow.readElfCompanionInto(table, sectionIndex, at, dst) }) { offset, length ->
                borrow.readElfCompanion(table, sectionIndex, offset, length)
            }

        /**
         * Opens several distinct roots without recursive calls and closes them in reverse order.
         */
        fun <T> useAll(
            sources: List<KernelSource>,
            checkpoint: OperationCheckpoint,
            operation: (List<SourceReader>) -> T
        ): T {
            val leases = ArrayList<ArtifactSource.ReadLease>(sources.size)
            val readers = ArrayList<SourceReader>(sources.size)
            var primary: Throwable? = null
            try {
                for (source in sources) {
                    checkpoint.check()
                    val lease =
                        try {
                            KernelSourceAccess.open(source)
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
                    val size =
                        try {
                            lease.size()
                        } catch (_: SecurityException) {
                            checkpoint.check()
                            throw InputFailed(StableCode("input.source_contract"))
                        } catch (_: Exception) {
                            checkpoint.check()
                            throw InputFailed(StableCode("input.source_contract"))
                        }
                    if (size < 0) throw InputFailed(StableCode("input.source_contract"))
                    readers.add(
                        SourceReader(size, checkpoint, false, { at, dst -> lease.readInto(at, dst) }) { offset, length ->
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

        /**
         * Runs a source operation under a lease, closes the source, and applies the requested
         * access-denial classification.
         */
        fun <T> use(
            source: KernelSource,
            checkpoint: OperationCheckpoint,
            classifyAccessDenial: Boolean = false,
            cleanupFailureDominates: Boolean = false,
            operation: (SourceReader) -> T
        ): T {
            checkpoint.check()
            val lease =
                try {
                    KernelSourceAccess.open(source)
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
                val size =
                    try {
                        lease.size()
                    } catch (_: SecurityException) {
                        checkpoint.check()
                        if (classifyAccessDenial) throw OptionalAccessDenied()
                        throw InputFailed(StableCode("input.source_contract"))
                    } catch (_: Exception) {
                        checkpoint.check()
                        throw InputFailed(StableCode("input.source_contract"))
                    }
                if (size < 0) throw InputFailed(StableCode("input.source_contract"))
                return operation(
                    SourceReader(size, checkpoint, classifyAccessDenial, { at, dst -> lease.readInto(at, dst) }) { offset, length ->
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
