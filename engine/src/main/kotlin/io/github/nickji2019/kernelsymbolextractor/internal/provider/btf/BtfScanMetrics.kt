/*
 * Tracks deterministic high-water metrics for BTF reads, caching, checkpoints, and traversal.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutType

/** Internal deterministic capacity evidence for parser tests; never exposed to callers. */
internal class BtfScanMetrics {
    var nameLookupPasses = 0L
        private set
    var nameLookupReuses = 0L
        private set
    var maxRetainedNameIds = 0L
        private set
    fun nameLookupStarted() { nameLookupPasses = plus(nameLookupPasses, 1) }
    fun nameLookupReused() { nameLookupReuses = plus(nameLookupReuses, 1) }
    fun nameLookupRetained(count: Long) { maxRetainedNameIds = maxOf(maxRetainedNameIds, count) }

    var layoutNodesCompiled = 0L
        private set
    var layoutReplayHits = 0L
        private set
    fun layoutNodeCompiled() { layoutNodesCompiled = plus(layoutNodesCompiled, 1) }
    fun layoutReplayHit() { layoutReplayHits = plus(layoutReplayHits, 1) }
    var streamMembersBuilt = 0L
        private set
    var streamMemberHits = 0L
        private set
    fun streamMemberBuilt() { streamMembersBuilt = plus(streamMembersBuilt, 1) }
    fun streamMemberHit() { streamMemberHits = plus(streamMemberHits, 1) }
    var streamShapesBuilt = 0L
        private set
    var streamShapeHits = 0L
        private set
    fun streamShapeBuilt() { streamShapesBuilt = plus(streamShapesBuilt, 1) }
    fun streamShapeHit() { streamShapeHits = plus(streamShapeHits, 1) }
    var randomRecordDecodes = 0L
        private set
    var recordCacheHits = 0L
        private set
    var maxCachedRecordEntries = 0
        private set

    fun randomRecordDecoded() { randomRecordDecodes = plus(randomRecordDecodes, 1) }
    fun recordCacheHit() { recordCacheHits = plus(recordCacheHits, 1) }
    fun recordCacheEntries(count: Int) { maxCachedRecordEntries = maxOf(maxCachedRecordEntries, count) }

    // Observations only. No parser branch depends on these counters or reference crossings.
    var structuralVisits = 0L
        private set
    var byteWork = 0L
        private set
    var saturated = false
        private set
    val producerLayout = LayoutMetrics()
    val validatorLayout = LayoutMetrics()
    var recoveryComparisons = 0L
        private set
    var recoveryModelNodesEstimated = 0L
        private set
    var recoveryModelCharactersEstimated = 0L
        private set

    /** A debug-only full-shape estimate, not the number of nodes actually visited by equals. */
    fun recoveryCompared(first: FactValue, other: FactValue) {
        recoveryComparisons = plus(recoveryComparisons, 1)
        if (first === other) return
        fun estimate(value: FactValue) {
            if (value !is FactValue.StructLayoutValue) return
            val pending = java.util.ArrayDeque<LayoutType>()
            pending.addLast(value.layout())
            while (pending.isNotEmpty()) {
                val node = pending.removeLast()
                recoveryModelNodesEstimated = plus(recoveryModelNodesEstimated, 1)
                when (node) {
                    is LayoutType.StructType -> {
                        recoveryModelCharactersEstimated = plus(recoveryModelCharactersEstimated, node.name().length.toLong())
                        for (member in node.members()) {
                            recoveryModelNodesEstimated = plus(recoveryModelNodesEstimated, 1)
                            recoveryModelCharactersEstimated = plus(recoveryModelCharactersEstimated, member.name().length.toLong())
                            pending.addLast(member.type())
                        }
                    }
                    is LayoutType.ArrayType -> pending.addLast(node.elementType())
                    is LayoutType.UnsupportedType ->
                        recoveryModelCharactersEstimated = plus(recoveryModelCharactersEstimated, node.reason().length.toLong())
                    else -> Unit
                }
            }
        }
        estimate(first)
        estimate(other)
    }

    val workCredits: Long
        get() = plus(structuralVisits, byteWork / 64 + if (byteWork % 64 == 0L) 0 else 1)

    fun workReferenceExceeded(reference: Long = 64L * 1024 * 1024): Boolean = workCredits > reference

    fun visit(count: Long = 1) { structuralVisits = plus(structuralVisits, count) }
    fun bytes(count: Long) { byteWork = plus(byteWork, count) }

    private fun plus(left: Long, right: Long): Long {
        if (right < 0 || left > Long.MAX_VALUE - right) {
            saturated = true
            return Long.MAX_VALUE
        }
        return left + right
    }

    /** Per-side logical token volume and actual channel transfers; no resource ownership. */
    inner class LayoutMetrics {
        var logicalBytes = 0L
            private set
        var processingBytes = 0L
            private set
        var readCalls = 0L
            private set
        var writeCalls = 0L
            private set
        var readBytes = 0L
            private set
        var writeBytes = 0L
            private set

        fun referenceExceeded(reference: Long = 64L * 1024 * 1024): Boolean = logicalBytes > reference

        fun token(frameBytes: Long, passes: Int) {
            logicalBytes = plus(logicalBytes, frameBytes)
            // Repeated saturating addition also covers derived multiplication overflow.
            repeat(passes) {
                processingBytes = plus(processingBytes, frameBytes)
                bytes(frameBytes)
            }
        }

        fun transferAttempt(write: Boolean) {
            if (write) writeCalls = plus(writeCalls, 1) else readCalls = plus(readCalls, 1)
        }

        fun transferred(write: Boolean, count: Int) {
            if (count <= 0) return
            if (write) writeBytes = plus(writeBytes, count.toLong())
            else readBytes = plus(readBytes, count.toLong())
        }
    }

    var candidatePayloadBytes = 0
        private set
    var candidateExtraCount = 0L
        private set
    var candidateSpillBytes = 0L
        private set
    var candidateBufferBytes = 0
        private set
    var candidateTouchedGroups = 0
        private set
    var candidateReads = 0L
        private set
    var candidateWrites = 0L
        private set

    fun candidatePages(bytes: Int) { candidatePayloadBytes = maxOf(candidatePayloadBytes, bytes) }
    fun candidateExtras(count: Long) { candidateExtraCount = maxOf(candidateExtraCount, count) }
    fun candidateSpill(bytes: Long) { candidateSpillBytes = maxOf(candidateSpillBytes, bytes) }
    fun candidateBuffer(bytes: Int) { candidateBufferBytes = maxOf(candidateBufferBytes, bytes) }
    fun candidateTouched(count: Int) { candidateTouchedGroups = maxOf(candidateTouchedGroups, count) }
    fun candidateTransfer(write: Boolean) { if (write) candidateWrites++ else candidateReads++ }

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

    var orderedRootDecodes = 0L
        private set

    fun orderedRootDecoded() {
        orderedRootDecodes++
    }

    var heapHighWaterBytes = 0L
        private set

    var nameDecodes = 0L
        private set

    var nameCacheHits = 0L
        private set

    var maxCachedNameEntries = 0
        private set

    var maxCachedNameBytes = 0L
        private set

    fun nameDecoded() {
        nameDecodes++
    }

    fun nameHit() {
        nameCacheHits++
    }

    fun nameCacheState(entries: Int, bytes: Long) {
        maxCachedNameEntries = maxOf(maxCachedNameEntries, entries)
        maxCachedNameBytes = maxOf(maxCachedNameBytes, bytes)
    }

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
