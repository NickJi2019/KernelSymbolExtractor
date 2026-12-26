/*
 * Parses the UEFI memory-map section embedded in a device-tree payload and retains exact matching
 * line ranges.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.physical

import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint

/** Strict parser for the custom UEFI [MemoryMap] payload text. */
internal class MemoryMapParser(private val checkpoint: OperationCheckpoint) {
    /** Stores a memory region's base, size, label, and original text-line range. */
    internal data class Entry(
        val base: Long,
        val size: Long,
        val label: String,
        val lineStart: Long,
        val lineLength: Long,
    )

    /** Reports malformed or unsupported memory-map text with its stable reason. */
    internal class Invalid(val reason: String) : RuntimeException(reason)

    /**
     * Returns every matching row in source order. Equal and conflicting declarations stay distinct.
     */
    fun parse(bytes: ByteArray, requestedLabel: String): List<Entry> {
        require(requestedLabel.isNotEmpty())
        validateEncoding(bytes)

        val textLength = if (bytes.lastOrNull() == 0.toByte()) bytes.size - 1 else bytes.size
        val entries = ArrayList<Entry>()
        var offset = 0
        var inMemoryMap = false
        var memoryMapSeen = false

        while (offset < textLength) {
            checkpoint.check()
            val lineStart = offset
            while (offset < textLength && bytes[offset] != '\n'.code.toByte()) {
                if (((offset - lineStart) and 0xfff) == 0) checkpoint.check()
                offset++
            }
            var contentEnd = offset
            if (offset < textLength) offset++
            if (contentEnd > lineStart && bytes[contentEnd - 1] == '\r'.code.toByte()) contentEnd--
            val line = asciiString(bytes, lineStart, contentEnd)
            val trimmed = trimHorizontal(line)

            if (trimmed.isEmpty() || trimmed.first() == '#') continue

            val header = sectionHeader(trimmed)
            if (header != null) {
                if (header == "MemoryMap") {
                    if (memoryMapSeen) invalid("physical_layout.memory_map_duplicate")
                    memoryMapSeen = true
                    inMemoryMap = true
                } else {
                    inMemoryMap = false
                }
                continue
            }

            if (!inMemoryMap) continue
            val fields = splitFields(line)
            if (fields.size != 8) invalid("physical_layout.memory_map_line")
            val base = parseHex(fields[0])
            val size = parseHex(fields[1])
            val label = parseLabel(fields[2])
            for (index in 3..7) if (!isToken(fields[index]))
                invalid("physical_layout.memory_map_line")
            validateRange(base, size)

            if (label == requestedLabel) {
                val length = contentEnd - lineStart
                entries.add(Entry(base, size, label, lineStart.toLong(), length.toLong()))
            }
        }
        return entries
    }

    /** Rejects non-ASCII bytes, interior NULs, and carriage returns not followed by line feeds. */
    private fun validateEncoding(bytes: ByteArray) {
        for (index in bytes.indices) {
            if ((index and 0xfff) == 0) checkpoint.check()
            val value = bytes[index].toInt() and 0xff
            if (value > 0x7f) invalid("physical_layout.text_encoding")
            if (value == 0 && index != bytes.lastIndex) invalid("physical_layout.text_encoding")
            if (value == '\r'.code &&
                (index + 1 >= bytes.size || bytes[index + 1] != '\n'.code.toByte()))
                invalid("physical_layout.memory_map_line")
        }
    }

    /** Recognizes a bracketed section header and returns its validated name. */
    private fun sectionHeader(line: String): String? {
        if (!line.startsWith('[') || !line.endsWith(']')) return null
        val name = line.substring(1, line.length - 1)
        if (name.isEmpty() || name.any { it.code !in 0x21..0x7e || it == '[' || it == ']' })
            return null
        return name
    }

    /** Splits a row on commas outside quoted fields and trims horizontal whitespace. */
    private fun splitFields(line: String): List<String> {
        val result = ArrayList<String>(8)
        var start = 0
        var quoted = false
        var index = 0
        while (index < line.length) {
            when (line[index]) {
                '"' -> quoted = !quoted
                ',' ->
                    if (!quoted) {
                        if (result.size == 8) invalid("physical_layout.memory_map_line")
                        result.add(trimHorizontal(line.substring(start, index)))
                        start = index + 1
                    }
            }
            index++
        }
        if (result.size == 8) invalid("physical_layout.memory_map_line")
        result.add(trimHorizontal(line.substring(start)))
        return result
    }

    /** Parses a hexadecimal field as an unsigned 64-bit bit pattern. */
    private fun parseHex(field: String): Long {
        if (field.length !in 3..18 ||
            !field.startsWith("0x") ||
            field.substring(2).any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' })
            invalid("physical_layout.memory_map_line")
        return try {
            java.lang.Long.parseUnsignedLong(field.substring(2), 16)
        } catch (_: NumberFormatException) {
            invalid("physical_layout.memory_map_line")
        }
    }

    /** Validates and removes quotes from a memory-region label. */
    private fun parseLabel(field: String): String {
        if (field.length < 3 || field.first() != '"' || field.last() != '"')
            invalid("physical_layout.memory_map_line")
        val label = field.substring(1, field.length - 1)
        if (label.length !in 1..32 ||
            label.any { it.code !in 0x20..0x7e || it == '"' || it == ',' })
            invalid("physical_layout.memory_map_line")
        return label
    }

    /** Checks that a field is an identifier-style token beginning with a letter. */
    private fun isToken(value: String): Boolean =
        value.isNotEmpty() &&
            (value[0] in 'A'..'Z' || value[0] in 'a'..'z') &&
            value.drop(1).all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' }

    /** Rejects empty, zero-sized, or wrapping unsigned address ranges. */
    private fun validateRange(base: Long, size: Long) {
        if (size == 0L) invalid("physical_layout.memory_map_line")
        val end = base + size
        if (java.lang.Long.compareUnsigned(end, base) <= 0)
            invalid("physical_layout.memory_map_line")
    }

    /** Decodes the selected byte range as US-ASCII. */
    private fun asciiString(bytes: ByteArray, start: Int, end: Int): String =
        String(bytes, start, end - start, Charsets.US_ASCII)

    /** Trims spaces and tabs from both ends of a field. */
    private fun trimHorizontal(value: String): String = value.trim(' ', '\t')

    /** Throws a parser failure with the supplied stable reason. */
    private fun invalid(reason: String): Nothing = throw Invalid(reason)
}
