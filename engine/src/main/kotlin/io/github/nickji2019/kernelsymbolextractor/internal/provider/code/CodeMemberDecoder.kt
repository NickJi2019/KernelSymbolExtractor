package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord

/** Feature-local typed decoder seam; the bridge adapts its backend into this contract. */
internal interface CodeMemberDecoder {
    fun decodeOne(encodedWordLe: Int, pcBits: Long, imageOffsetBits: Long): Step
    fun close(): CloseResult

    fun interface Factory {
        fun open(): OpenResult
    }

    enum class Failure {
        NATIVE_UNAVAILABLE, VERSION_MISMATCH, OPEN_FAILED, OPTION_FAILED,
        ALLOCATION_FAILED, INVALID_PC, ADDRESS_OVERFLOW, DECODE_FAILED,
        THREAD_VIOLATION, CLOSED, CLEANUP_FAILED,
    }

    sealed interface OpenResult {
        data class Ready(val decoder: CodeMemberDecoder) : OpenResult
        data class Failed(val failure: Failure) : OpenResult
        data class HandoffFailed(val cleanupFailed: Boolean) : OpenResult
    }

    sealed interface Step {
        data class Record(val record: CodeWordRecord) : Step
        data class Failed(val failure: Failure) : Step
    }

    sealed interface CloseResult {
        data object Closed : CloseResult
        data class Failed(val failure: Failure) : CloseResult
    }
}
