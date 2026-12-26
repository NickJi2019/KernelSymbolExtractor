/*
 * Tests shared lexical rules for symbol text records and bounded streaming probes.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/** Checks symbol-text record syntax consistently across parsers. */
class SymbolTextRecordSyntaxTest {
    /** Verifies shared syntax enforces address, type, name, and module rules. */
    @Test
    fun sharedSyntaxKeepsAddressTypeNameAndModuleRules() {
        val saved = parse(" \tffffffffffffffff X snow雪\r", SourceKind.KALLSYMS_TEXT)
        val record =
            assertInstanceOf(SymbolTextRecordSyntax.ParsedLine.Valid::class.java, saved).record
        assertEquals(-1L, record.address)
        assertEquals('X', record.type)
        assertEquals("snow雪", record.name)
        assertEquals(null, record.module)

        val proc =
            assertInstanceOf(
                    SymbolTextRecordSyntax.ParsedLine.Valid::class.java,
                    parse("0 t name [x]", SourceKind.PROC_KALLSYMS))
                .record
        assertEquals("[x]", proc.module)
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Valid::class.java,
            parse("0 A absolute", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0 T name [x]", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0 T name []", SourceKind.KALLSYMS_TEXT))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Valid::class.java,
            parse("0 T name [x]", SourceKind.KALLSYMS_TEXT))
    }

    /** Verifies shared syntax uses strict UTF-8, ASCII separators, and the name predicate. */
    @Test
    fun sharedSyntaxUsesStrictUtf8AsciiSeparatorsAndNamePredicate() {
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            SymbolTextRecordSyntax.parse(
                byteArrayOf(0x30, 0x20, 0x54, 0x20, 0x61, 0xC3.toByte()), 6, SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0 T name\u00a0suffix", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0\u00a0T name", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0 T name\u0000", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Malformed::class.java,
            parse("0  T  name extra", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Empty::class.java,
            parse(" \t\r", SourceKind.SYSTEM_MAP))
        assertInstanceOf(
            SymbolTextRecordSyntax.ParsedLine.Valid::class.java,
            parse("0  T name", SourceKind.SYSTEM_MAP))
    }

    /** Verifies bounded streaming probes match legacy first-line lexical outcomes. */
    @Test
    fun boundedStreamingProbeMatchesLegacyFirstLineLexicalOutcome() {
        val cases =
            listOf(
                " \t0 T snow雪\r".toByteArray(Charsets.UTF_8) to SourceKind.SYSTEM_MAP,
                "ffffffffffffffff x _text [module]".toByteArray(Charsets.UTF_8) to
                    SourceKind.KALLSYMS_TEXT,
                "0 T name []".toByteArray(Charsets.UTF_8) to SourceKind.KALLSYMS_TEXT,
                "0 T bad\u00a0name".toByteArray(Charsets.UTF_8) to SourceKind.SYSTEM_MAP,
                byteArrayOf(0x30, 0x20, 0x54, 0x20, 0x61, 0xc3.toByte()) to SourceKind.SYSTEM_MAP,
                " \t\r".toByteArray(Charsets.UTF_8) to SourceKind.PROC_KALLSYMS,
            )
        for ((bytes, kind) in cases) {
            val syntax = SymbolTextRecordSyntax.parse(bytes, bytes.size, kind)
            val expected =
                when (syntax) {
                    SymbolTextRecordSyntax.ParsedLine.Empty ->
                        SymbolTextRecordSyntax.StreamLine.EMPTY
                    SymbolTextRecordSyntax.ParsedLine.Malformed ->
                        SymbolTextRecordSyntax.StreamLine.MALFORMED
                    is SymbolTextRecordSyntax.ParsedLine.Valid ->
                        SymbolTextRecordSyntax.StreamLine.VALID
                }
            val streaming = SymbolTextRecordSyntax.StreamingParser(kind)
            bytes.forEach { streaming.offer(it.toInt() and 0xff) }
            assertEquals(
                expected, streaming.finish(), "kind=$kind bytes=${bytes.contentToString()}")
        }
    }

    /** Parses a string as a symbol record for the requested source kind. */
    private fun parse(value: String, kind: SourceKind) =
        SymbolTextRecordSyntax.parse(
            value.toByteArray(Charsets.UTF_8), value.toByteArray(Charsets.UTF_8).size, kind)
}
