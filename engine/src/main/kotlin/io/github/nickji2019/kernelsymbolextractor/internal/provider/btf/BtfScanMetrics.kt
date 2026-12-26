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

    fun read(length: Int) {
        maxReadBytes = maxOf(maxReadBytes, length)
        sample()
    }

    fun cached(length: Int) {
        maxCachedBytes = maxOf(maxCachedBytes, length)
        sample()
    }

    fun checkpoint(pages: Int) {
        maxCheckpointPages = maxOf(maxCheckpointPages, pages)
        sample()
    }

    fun hit(count: Int) {
        maxNameHits = maxOf(maxNameHits, count)
        sample()
    }

    fun path(frames: Int) {
        maxPathFrames = maxOf(maxPathFrames, frames)
        sample()
    }

    fun typePass() {
        completeTypePasses++
        sample()
    }

    fun sample() {
        val runtime = Runtime.getRuntime()
        heapHighWaterBytes = maxOf(
            heapHighWaterBytes,
            runtime.totalMemory() - runtime.freeMemory()
        )
    }
}
