/*
 * Defines the accepted syntax and streaming validation for text symbol records.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Groups parsing structures and functions for System.map and kallsyms text lines. */
internal object SymbolTextRecordSyntax {
    /** Stores the address, type, name, and optional module from one valid text record. */
    internal data class Record(
        val address: Long,
        val type: Char,
        val name: String,
        val module: String?
    )

    /** Represents an empty, valid, or malformed parsed line. */
    internal sealed interface ParsedLine {
        /** Marks a line with no record content. */
        data object Empty : ParsedLine

        /** Carries a successfully parsed symbol record. */
        data class Valid(val record: Record) : ParsedLine

        /** Marks a line that does not conform to the accepted record syntax. */
        data object Malformed : ParsedLine
    }

    /** Classifies the result of validating one streamed line. */
    internal enum class StreamLine {
        EMPTY,
        VALID,
        MALFORMED
    }

    /** Bounded-memory validator for the first record probe; it retains tokens, never the line. */
    internal class StreamingParser(private val kind: SourceKind) {
        private var pendingCr = false
        private var malformed = false
        private var utf8Remaining = 0
        private var codePoint = 0
        private var minimumCodePoint = 0
        private var fields = 0
        private var currentField = -1
        private val address = StringBuilder(16)
        private var typeLength = 0
        private var nameLength = 0L
        private var moduleLength = 0L
        private var moduleFirst = '\u0000'
        private var moduleLast = '\u0000'

        /** Feeds one byte into the streaming syntax validator. */
        fun offer(byte: Int) {
            if (pendingCr) {
                acceptContentByte(13)
                pendingCr = false
            }
            if (byte == 13) pendingCr = true else acceptContentByte(byte and 0xff)
        }

        /** Finalizes the current line and reports whether it is empty, valid, or malformed. */
        fun finish(): StreamLine {
            // A single trailing CR is removed by the legacy line rule.
            pendingCr = false
            if (utf8Remaining != 0) malformed = true
            if (malformed) return StreamLine.MALFORMED
            if (fields == 0) return StreamLine.EMPTY
            if (fields !in 3..4 ||
                typeLength != 1 ||
                nameLength == 0L ||
                (fields == 4 &&
                    (kind == SourceKind.SYSTEM_MAP ||
                        moduleLength < 3L ||
                        moduleFirst != '[' ||
                        moduleLast != ']')))
                return StreamLine.MALFORMED
            try {
                java.lang.Long.parseUnsignedLong(address.toString(), 16)
            } catch (_: NumberFormatException) {
                return StreamLine.MALFORMED
            }
            return StreamLine.VALID
        }

        /** Reports the retained storage size used by the first-record probe test. */
        internal fun retainedProbeStorageBytesForTest(): Int = address.capacity() * Char.SIZE_BYTES

        /** Processes a content byte after carriage-return handling. */
        private fun acceptContentByte(byte: Int) {
            if (utf8Remaining == 0) {
                when {
                    byte == 0x20 || byte == 0x09 -> {
                        currentField = -1
                        return
                    }

                    byte <= 0x7f -> {
                        acceptChar(byte.toChar())
                        return
                    }

                    byte in 0xc2..0xdf -> {
                        utf8Remaining = 1
                        codePoint = byte and 0x1f
                        minimumCodePoint = 0x80
                    }

                    byte in 0xe0..0xef -> {
                        utf8Remaining = 2
                        codePoint = byte and 0x0f
                        minimumCodePoint = 0x800
                    }

                    byte in 0xf0..0xf4 -> {
                        utf8Remaining = 3
                        codePoint = byte and 0x07
                        minimumCodePoint = 0x10000
                    }

                    else -> malformed = true
                }
                return
            }
            if (byte !in 0x80..0xbf) {
                malformed = true
                utf8Remaining = 0
                return
            }
            codePoint = (codePoint shl 6) or (byte and 0x3f)
            utf8Remaining--
            if (utf8Remaining == 0) {
                if (codePoint < minimumCodePoint ||
                    codePoint > 0x10ffff ||
                    codePoint in 0xd800..0xdfff) {
                    malformed = true
                    return
                }
                if (codePoint <= 0xffff) acceptChar(codePoint.toChar())
                else {
                    val scalar = codePoint - 0x10000
                    acceptChar((0xd800 + (scalar shr 10)).toChar())
                    acceptChar((0xdc00 + (scalar and 0x3ff)).toChar())
                }
            }
        }

        /**
         * Adds a decoded character to the current field and validates its field-specific
         * constraints.
         */
        private fun acceptChar(character: Char) {
            if (currentField < 0) {
                fields++
                currentField = fields - 1
                if (fields > 4 || (kind == SourceKind.SYSTEM_MAP && fields > 3)) malformed = true
            }
            when (currentField) {
                0 -> {
                    if (address.length == 16 ||
                        !(character in '0'..'9' || character in 'a'..'f' || character in 'A'..'F'))
                        malformed = true
                    else address.append(character)
                }

                1 -> {
                    typeLength++
                    if (typeLength > 1) malformed = true
                }

                2 -> {
                    nameLength++
                    if (invalidNameCharacter(character)) malformed = true
                }

                3 -> {
                    if (moduleLength == 0L) moduleFirst = character
                    moduleLast = character
                    moduleLength++
                }
            }
        }
    }

    private val separators = Regex("[ \\t]+")

    /** Decodes and validates one complete text record from the supplied byte array. */
    fun parse(bytes: ByteArray, length: Int, kind: SourceKind): ParsedLine {
        val contentLength =
            if (length > 0 && bytes[length - 1] == 13.toByte()) length - 1 else length
        val text =
            try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, contentLength))
                    .toString()
                    .trim(' ', '\t')
            } catch (_: CharacterCodingException) {
                return ParsedLine.Malformed
            }
        if (text.isEmpty()) return ParsedLine.Empty
        val parts = text.split(separators)
        if (parts.size !in 3..4 ||
            parts[0].length !in 1..16 ||
            !parts[0].all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } ||
            parts[1].length != 1 ||
            parts[2].isEmpty() ||
            parts[2].any(::invalidNameCharacter) ||
            (parts.size == 4 &&
                (kind == SourceKind.SYSTEM_MAP ||
                    parts[3].length < 3 ||
                    !parts[3].startsWith('[') ||
                    !parts[3].endsWith(']'))))
            return ParsedLine.Malformed
        val address =
            try {
                java.lang.Long.parseUnsignedLong(parts[0], 16)
            } catch (_: NumberFormatException) {
                return ParsedLine.Malformed
            }
        return ParsedLine.Valid(Record(address, parts[1][0], parts[2], parts.getOrNull(3)))
    }

    /** Identifies whitespace and control characters that are not allowed in a symbol name. */
    private fun invalidNameCharacter(character: Char): Boolean =
        Character.isWhitespace(character) ||
            Character.isSpaceChar(character) ||
            Character.isISOControl(character)
}
