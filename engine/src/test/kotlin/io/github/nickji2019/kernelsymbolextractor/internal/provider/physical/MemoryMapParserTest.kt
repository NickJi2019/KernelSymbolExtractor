/*
 * Checks memory-map parsing of line endings, labels, encoding, and unsigned address ranges.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.physical

import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Checks parsing of physical memory-map text into matching address candidates. */
class MemoryMapParserTest {
    /** Parses memory-map text and selects entries matching the requested label. */
    private fun parse(text: String, label: String = "Kernel") =
        MemoryMapParser(OperationCheckpoint()).parse(text.toByteArray(Charsets.US_ASCII), label)

    /** Verifies that accepts lf cr lf and unterminated last line preserving each matching line. */
    @Test
    fun acceptsLfCrLfAndUnterminatedLastLinePreservingEachMatchingLine() {
        val text =
            """
            # firmware table
            [Config]
            arbitrary config text
            [MemoryMap]
            0xA8000000, 0x10000000, "Kernel", A, B, C, D, E
            0xa8000000,0x10000000,"Kernel",BootServicesData,WB,ReadWrite,SpecificPurpose,Present
        """
                .trimIndent()
                .replace(", E\n", ", E\r\n")
        val rows = parse(text)
        assertEquals(2, rows.size)
        assertEquals(0xA8000000L, rows[0].base)
        assertEquals(0x10000000L, rows[0].size)
        assertEquals("Kernel", rows[1].label)
        assertEquals(text.indexOf("0xA8000000").toLong(), rows[0].lineStart)
        assertEquals(
            "0xA8000000, 0x10000000, \"Kernel\", A, B, C, D, E".length.toLong(), rows[0].lineLength)
    }

    /**
     * Verifies that preserves a301 so property relative line byte bounds across cr lf and
     * unterminated end.
     */
    @Test
    fun preservesA301SoPropertyRelativeLineByteBoundsAcrossCrLfAndUnterminatedEnd() {
        val a301SoRow =
            "0xA8000000, 0x10000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN"
        val finalRow =
            "0xB8000000, 0x01000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN"
        val prefix = "[MemoryMap]\n#" + "x".repeat(2509) + "\n"
        assertEquals(2523, prefix.toByteArray(Charsets.US_ASCII).size)
        val text = prefix + a301SoRow + "\r\n" + finalRow

        val rows = parse(text)
        assertEquals(2, rows.size)
        assertEquals(0xA8000000L, rows[0].base)
        assertEquals(0x10000000L, rows[0].size)
        assertEquals(2523L, rows[0].lineStart)
        assertEquals(a301SoRow.length.toLong(), rows[0].lineLength)
        assertEquals((2523 + a301SoRow.length + 2).toLong(), rows[1].lineStart)
        assertEquals(finalRow.length.toLong(), rows[1].lineLength)
    }

    /** Verifies that accepts one trailing nul and ignores other sections and nonmatching labels. */
    @Test
    fun acceptsOneTrailingNulAndIgnoresOtherSectionsAndNonmatchingLabels() {
        val text = "[MemoryMap]\n0x10,0x20,\"Other\",A,B,C,D,E\n[Config]\nnot a memory row\n"
        assertEquals(emptyList<MemoryMapParser.Entry>(), parse(text + '\u0000', "Kernel"))
        assertEquals(1, parse(text, "Other").size)
    }

    /** Verifies that malformed map never returns partial candidates. */
    @Test
    fun malformedMapNeverReturnsPartialCandidates() {
        val cases =
            listOf(
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E\nnot-a-row",
                "physical_layout.memory_map_duplicate" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E\n[MemoryMap]",
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E,extra",
                "physical_layout.memory_map_line" to "[MemoryMap]\n10,0x20,\"Kernel\",A,B,C,D,E",
                "physical_layout.memory_map_line" to "[MemoryMap]\n0x10,0,\"Kernel\",A,B,C,D,E",
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0xffffffffffffffff,0x1,\"Kernel\",A,B,C,D,E",
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E\rbroken",
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E # tail",
                "physical_layout.memory_map_line" to "[MemoryMap]\n0x10,0x20,\"Kernel, A,B,C,D,E",
                "physical_layout.memory_map_line" to
                    "[MemoryMap]\n0x10,0x20,\"Kernel\",9bad,B,C,D,E",
            )
        for ((expectedReason, input) in cases) {
            val error = assertThrows(MemoryMapParser.Invalid::class.java) { parse(input) }
            assertEquals(expectedReason, error.reason, input)
        }
    }

    /** Verifies that invalid encoding and multiple trailing nuls are rejected. */
    @Test
    fun invalidEncodingAndMultipleTrailingNulsAreRejected() {
        val base = "[MemoryMap]\n0x10,0x20,\"Kernel\",A,B,C,D,E".toByteArray(Charsets.US_ASCII)
        val nonAscii = base + byteArrayOf(0x80.toByte())
        val interiorNul = base.copyOfRange(0, 10) + byteArrayOf(0) + base.copyOfRange(10, base.size)
        val doubleNul = base + byteArrayOf(0, 0)
        for (input in listOf(nonAscii, interiorNul, doubleNul)) {
            val error =
                assertThrows(MemoryMapParser.Invalid::class.java) {
                    MemoryMapParser(OperationCheckpoint()).parse(input, "Kernel")
                }
            assertEquals("physical_layout.text_encoding", error.reason)
        }
    }

    /** Verifies that uint64 high bit range is accepted when exclusive end does not wrap. */
    @Test
    fun uint64HighBitRangeIsAcceptedWhenExclusiveEndDoesNotWrap() {
        val row = "[MemoryMap]\n0x8000000000000000,0x1,\"Kernel\",A,B,C,D,E"
        val entry = parse(row).single()
        assertEquals(Long.MIN_VALUE, entry.base)
        assertEquals(1L, entry.size)
    }
}
