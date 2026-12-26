/*
 * Tracks deterministic high-water metrics for BTF reads, caching, checkpoints, and traversal.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

/** Internal deterministic capacity evidence for parser tests; never exposed to callers. */
internal class BtfScanMetrics {
    var maxReadBytes = 0
        private set

    var maxCachedBytes = 0
        private set

    var maxCheckpointPages = 0
        private set

    var maxNameHits = 0
        private set

    var maxPathFrames = 0
        private set

    var completeTypePasses = 0
        private set

    var heapHighWaterBytes = 0L
        private set

    /** Updates the largest observed read size and samples current heap use. */
    fun read(length: Int) {
        maxReadBytes = maxOf(maxReadBytes, length)
        sample()
    }

    /** Updates the largest observed cached byte count and samples current heap use. */
    fun cached(length: Int) {
        maxCachedBytes = maxOf(maxCachedBytes, length)
        sample()
    }

    /** Updates the largest observed checkpoint-page count and samples current heap use. */
    fun checkpoint(pages: Int) {
        maxCheckpointPages = maxOf(maxCheckpointPages, pages)
        sample()
    }

    /** Updates the largest number of name hits and samples current heap use. */
    fun hit(count: Int) {
        maxNameHits = maxOf(maxNameHits, count)
        sample()
    }

    /** Updates the largest active member-path depth and samples current heap use. */
    fun path(frames: Int) {
        maxPathFrames = maxOf(maxPathFrames, frames)
        sample()
    }

    /** Counts a complete type-table pass and samples current heap use. */
    fun typePass() {
        completeTypePasses++
        sample()
    }

    /** Records a heap-use sample and retains the largest observed value. */
    fun sample() {
        val runtime = Runtime.getRuntime()
        heapHighWaterBytes = maxOf(heapHighWaterBytes, runtime.totalMemory() - runtime.freeMemory())
    }
}
