/*
 * Provides a private file-backed scratch image for decoded data that must support random reads.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.image

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** Per-call fault seam used by resource lifecycle tests; production uses NONE. */
interface ScratchImageFaults {
    /** Provides the test seam invoked immediately before scratch file creation. */
    fun beforeCreate() {}

    /** Provides the test seam invoked before bytes are appended to scratch storage. */
    fun beforeAppend() {}

    /** Provides the test seam invoked before bytes are read from scratch storage. */
    fun beforeRead() {}

    /** Provides the test seam invoked before scratch files and their directory are deleted. */
    fun beforeDelete() {}

    companion object {
        val NONE: ScratchImageFaults = object : ScratchImageFaults {}
    }
}

/** Private per-call random-read scratch for a decoded Image. */
internal class ScratchImage
private constructor(
    private val directory: Path,
    private val file: Path,
    private val channel: FileChannel,
    private val checkpoint: OperationCheckpoint,
    private val faults: ScratchImageFaults
) : BoundedReader, ImageOutput, AutoCloseable {
    override var size = 0L
        private set

    private var writable = true
    private var closed = false

    /**
     * Writes the selected bytes at the current end of the scratch image, checking cancellation and
     * write progress.
     */
    override fun append(bytes: ByteArray, offset: Int, count: Int) {
        checkpoint.check()
        faults.beforeAppend()
        if (!writable ||
            count < 0 ||
            offset < 0 ||
            offset > bytes.size - count ||
            size > Long.MAX_VALUE - count)
            throw InputFailed(StableCode("scratch.invalid_write"))
        val buffer = ByteBuffer.wrap(bytes, offset, count)
        var position = size
        try {
            while (buffer.hasRemaining()) {
                checkpoint.check()
                val written = channel.write(buffer, position)
                if (written <= 0) throw InputFailed(StableCode("scratch.write_failed"))
                position += written
            }
            size = position
        } catch (stopped: OperationStop) {
            throw stopped
        } catch (failure: InputFailed) {
            throw failure
        } catch (_: Exception) {
            throw InputFailed(StableCode("scratch.write_failed"))
        }
    }

    /** Marks the scratch image read-only so subsequent random reads are allowed. */
    fun finish() {
        writable = false
    }

    /** Reads an exact in-bounds range from a finished scratch image. */
    override fun readFully(offset: Long, length: Int): ByteBuffer {
        if (length !in 1..KernelResource.MAX_READ_BYTES) throw InputFailed(StableCode("scratch.invalid_range"))
        val output = ByteBuffer.allocate(length)
        readInto(offset, output)
        return output.flip().asReadOnlyBuffer()
    }

    override fun readInto(offset: Long, buffer: ByteBuffer) {
        val length = buffer.remaining()
        val initial = buffer.position()
        checkpoint.check()
        faults.beforeRead()
        if (writable ||
            length !in 1..KernelResource.MAX_READ_BYTES ||
            offset < 0 ||
            offset > size ||
            length.toLong() > size - offset)
            throw InputFailed(StableCode("scratch.invalid_range"))
        try {
            while (buffer.hasRemaining()) {
                checkpoint.check()
                val read = channel.read(buffer, offset + buffer.position() - initial)
                if (read <= 0) throw InputFailed(StableCode("scratch.read_failed"))
            }
        } catch (stopped: OperationStop) {
            throw stopped
        } catch (failure: InputFailed) {
            throw failure
        } catch (_: Exception) {
            throw InputFailed(StableCode("scratch.read_failed"))
        }
        checkpoint.check()
    }

    /**
     * Closes the channel and deletes the scratch file and directory, preserving cleanup failures.
     */
    override fun close() {
        if (closed) return
        closed = true
        var failure: Throwable? = null
        try {
            channel.close()
        } catch (error: Throwable) {
            failure = error
        }
        try {
            faults.beforeDelete()
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        try {
            Files.deleteIfExists(file)
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        try {
            Files.deleteIfExists(directory)
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        if (failure != null) throw InputCleanupFailed(failure)
    }

    companion object {
        /**
         * Creates a scratch image, runs the callback, and closes the image even when the callback
         * fails.
         */
        fun <T> use(
            checkpoint: OperationCheckpoint,
            faults: ScratchImageFaults = ScratchImageFaults.NONE,
            action: (ScratchImage) -> T
        ): T {
            val scratch = create(checkpoint, faults)
            var primary: Throwable? = null
            try {
                return action(scratch)
            } catch (error: Throwable) {
                primary = error
                throw error
            } finally {
                try {
                    scratch.close()
                } catch (cleanup: InputCleanupFailed) {
                    if (primary != null) cleanup.addSuppressed(primary)
                    throw cleanup
                }
            }
        }

        /** Creates a private temporary directory and file for checkpointed scratch image I/O. */
        fun create(checkpoint: OperationCheckpoint, faults: ScratchImageFaults): ScratchImage {
            checkpoint.check()
            faults.beforeCreate()
            var directory: Path? = null
            try {
                val attributes =
                    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
                        arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
                    else emptyArray()
                directory = Files.createTempDirectory("kse-image-", *attributes)
                val file = directory.resolve("image")
                val channel =
                    FileChannel.open(
                        file,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.READ,
                        StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS)
                return ScratchImage(directory, file, channel, checkpoint, faults)
            } catch (createFailure: Exception) {
                var cleanupFailure: Throwable? = null
                if (directory != null) {
                    try {
                        Files.deleteIfExists(directory.resolve("image"))
                    } catch (error: Exception) {
                        cleanupFailure = error
                    }
                    try {
                        Files.deleteIfExists(directory)
                    } catch (error: Exception) {
                        if (cleanupFailure == null) cleanupFailure = error
                        else cleanupFailure.addSuppressed(error)
                    }
                }
                if (cleanupFailure != null) {
                    cleanupFailure.addSuppressed(createFailure)
                    throw InputCleanupFailed(cleanupFailure)
                }
                throw InputFailed(StableCode("scratch.create_failed"))
            }
        }
    }
}
