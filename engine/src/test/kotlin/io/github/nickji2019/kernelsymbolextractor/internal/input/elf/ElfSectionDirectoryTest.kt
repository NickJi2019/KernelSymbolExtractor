/*
 * Tests ELF section-directory decoding, bounds, selection, and section-level failures.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks ELF section directory parsing and candidate selection behavior. */
internal class ElfSectionDirectoryTest {
    /** Provides a bounded reader over an in-memory byte array. */
    private class Bytes(private val content: ByteArray) : BoundedReader {
        override val size: Long
            get() = content.size.toLong()

        val readOffsets = HashMap<Long, Int>()

        /** Returns the requested range from the in-memory reader. */
        override fun readFully(offset: Long, length: Int): ByteBuffer {
            require(offset >= 0 && length > 0 && offset + length <= content.size)
            readOffsets.merge(offset, 1, Int::plus)
            return ModelSupport.copyBytes(
                ByteBuffer.wrap(content, offset.toInt(), length).slice().asReadOnlyBuffer())
        }
    }

    /** Verifies extended section count decoding and one-time reads of each section header. */
    @Test
    fun decodesExtendedSectionCountAndEachHeaderOnce() {
        val count = 0xff00
        val tableBytes = count * 64
        val namesOffset = 64 + tableBytes
        val bytes = ByteArray(namesOffset + 7)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        header
            .put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        header
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 0)
            .putShort(62, (count - 1).toShort())
        header.putLong(64 + 32, count.toLong())
        for (index in 1 until count - 1) {
            val section = 64 + index * 64
            header.putInt(section, 1).putInt(section + 4, 1)
        }
        val namesHeader = 64 + (count - 1) * 64
        header
            .putInt(namesHeader + 4, 3)
            .putLong(namesHeader + 24, namesOffset.toLong())
            .putLong(namesHeader + 32, 7)
        bytes[namesOffset] = 0
        for (index in 1..5) bytes[namesOffset + index] = 'x'.code.toByte()
        bytes[namesOffset + 6] = 0
        val source = Bytes(bytes)
        val directory = ElfSectionDirectory.read(source, OperationCheckpoint())
        assertEquals(count, directory.sections.size)
        assertEquals(count - 1, directory.nameTableIndex)
        assertEquals(Endianness.LITTLE, directory.endianness)
        for (index in 0 until count) {
            val offset = 64L + index * 64L
            assertEquals(1, source.readOffsets[offset], "section header $index read count")
        }
        for (index in 1 until count - 1) assertEquals(
            "xxxxx", directory.name(directory.sections[index], OperationCheckpoint()))
        assertEquals(
            1, source.readOffsets[namesOffset + 1L], "same sh_name offset reads its bytes once")

        val classifierSource = Bytes(bytes)
        val classified =
            ElfVmlinuxResourceClassifier.classify(classifierSource, OperationCheckpoint())
        assertEquals(0, classified.resources.size)
        assertEquals(
            1,
            classifierSource.readOffsets[namesOffset + 1L],
            "classifier selector result is cached by repeated sh_name across all 65,278 descriptors")
    }

    /** Verifies an empty string table is accepted when every section name offset is zero. */
    @Test
    fun acceptsEmptyStringTableWhenEverySectionNameOffsetIsZero() {
        val bytes = tinyElf()
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val shoff = 64
        h.putLong(shoff + 64 + 24, bytes.size.toLong()).putLong(shoff + 64 + 32, 0)
        for (index in 0 until h.getShort(60).toInt()) h.putInt(shoff + index * 64, 0)
        val directory = ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
        assertEquals(1, directory.nameTableIndex)
        assertTrue(directory.sections.all { directory.name(it, OperationCheckpoint()).isEmpty() })
    }

    /** Verifies header size and section-entry width use their specified failure stages. */
    @Test
    fun headerSizeAndSectionEntryWidthUseTheirSpecifiedFailureStages() {
        val badHeaderSize =
            tinyElf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(52, 63) }
        val headerFailure =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(badHeaderSize), OperationCheckpoint())
            }
        assertEquals(SourceState.SOURCE_CORRUPT, headerFailure.state)
        val badSectionWidth =
            tinyElf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(58, 56) }
        val widthFailure =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(badSectionWidth), OperationCheckpoint())
            }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, widthFailure.state)
        assertEquals("input.format_unsupported", widthFailure.reason)
    }

    /** Verifies effective section count is capped before directory allocation. */
    @Test
    fun capsEffectiveSectionCountBeforeAllocatingDirectory() {
        val prefix = ByteArray(128)
        val h = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN)
        h.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        h.put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 0)
        h.putLong(64 + 32, Int.MAX_VALUE.toLong() + 1)
        val sparse =
            object : BoundedReader {
                override val size = Long.MAX_VALUE

                /** Reads a section-directory range from the test reader. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    require(length > 0 && offset >= 0 && offset + length <= prefix.size)
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(prefix, offset.toInt(), length).slice().asReadOnlyBuffer())
                }
            }
        val failure =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(sparse, OperationCheckpoint())
            }
        assertEquals(SourceState.LIMIT_EXCEEDED, failure.state)
        assertEquals("input.elf_section_limit", failure.reason)
    }

    /** Verifies ELF32 is unsupported and big-endian ELF64 is accepted. */
    @Test
    fun elf32IsUnsupportedAndBigEndianElf64IsAccepted() {
        val elf32 = tinyElf().also { it[4] = 1 }
        val unsupported =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(elf32), OperationCheckpoint())
            }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, unsupported.state)
        val bigEndian = ByteArray(64)
        val h = ByteBuffer.wrap(bigEndian).order(ByteOrder.BIG_ENDIAN)
        h.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        h.put(4, 2)
            .put(5, 2)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putShort(52, 64)
        assertEquals(
            Endianness.BIG,
            ElfSectionDirectory.read(Bytes(bigEndian), OperationCheckpoint()).endianness)
    }

    /** Verifies a program-header range overlapping the ELF header is rejected. */
    @Test
    fun rejectsProgramHeaderRangeThatOverlapsElfHeader() {
        val bytes = ByteArray(128)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        header
            .put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        header
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(32, 60)
            .putShort(52, 64)
            .putShort(54, 56)
            .putShort(56, 1)
        val invalid =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
            }
        assertEquals(SourceState.SOURCE_CORRUPT, invalid.state)
        assertEquals("input.elf_corrupt", invalid.reason)
    }

    /** Verifies an ELF with no section directory is a valid empty directory. */
    @Test
    fun noSectionDirectoryIsAValidEmptyElfDirectory() {
        val bytes = ByteArray(64)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        header
            .put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        header
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putShort(52, 64)
        val directory = ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
        assertEquals(emptyList<ElfSectionDirectory.Section>(), directory.sections)
        assertNull(directory.nameTableIndex)
    }

    /** Verifies extended section-name table index resolution. */
    @Test
    fun resolvesExtendedSectionNameTableIndex() {
        val count = 0xff01
        val tableOffset = 64
        val nameIndex = 0xff00
        val namesOffset = tableOffset + count * 64
        val bytes = ByteArray(namesOffset + 1)
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        h.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        h.put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, tableOffset.toLong())
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 0)
            .putShort(62, 0xffff.toShort())
        h.putLong(tableOffset + 32, count.toLong()).putInt(tableOffset + 40, nameIndex)
        val namesHeader = tableOffset + nameIndex * 64
        h.putInt(namesHeader + 4, 3)
            .putLong(namesHeader + 24, namesOffset.toLong())
            .putLong(namesHeader + 32, 1)
        val directory = ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
        assertEquals(count, directory.sections.size)
        assertEquals(nameIndex, directory.nameTableIndex)
    }

    /** Verifies extended program-header count resolution alongside an adjacent directory. */
    @Test
    fun resolvesExtendedProgramHeaderCountAndAdjacentDirectory() {
        val phCount = 0xffff
        val phOffset = 64
        val phBytes = phCount * 56
        val shOffset = phOffset + phBytes
        val bytes = ByteArray(shOffset + 64)
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        h.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        h.put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(32, phOffset.toLong())
            .putLong(40, shOffset.toLong())
            .putShort(52, 64)
            .putShort(54, 56)
            .putShort(56, 0xffff.toShort())
            .putShort(58, 64)
            .putShort(60, 1)
        h.putInt(shOffset + 44, phCount)
        val directory = ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
        assertEquals(1, directory.sections.size)
    }

    /**
     * Verifies an exact BTF section name wins a symbol-table type collision while other views
     * remain available.
     */
    @Test
    fun exactBtfNameWinsSymtabTypeCollisionAndLeavesOtherViewsAvailable() {
        val classified =
            ElfVmlinuxResourceClassifier.classify(
                Bytes(tinyElf(btfAsSymtab = true)), OperationCheckpoint())
        assertEquals(
            listOf(ElfResourceSpec.Type.SYMBOLS, ElfResourceSpec.Type.DATA),
            classified.resources.map { it.type })
        val btf = classified.attempts.single { it.child == 2 }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, btf.state)
        assertEquals("btf.section_unsupported", btf.code)
        assertEquals(SourceState.READY, classified.attempts.single { it.child == 3 }.state)
        assertEquals(Endianness.LITTLE, classified.endianness)
    }

    /** Verifies duplicate symbol tables are ambiguous without suppressing BTF or data views. */
    @Test
    fun duplicateSymbolTablesAreAmbiguousWithoutSuppressingBtfAndData() {
        val classified =
            ElfVmlinuxResourceClassifier.classify(
                Bytes(tinyElf(duplicateSymtab = true)), OperationCheckpoint())
        assertEquals(
            listOf(ElfResourceSpec.Type.BTF, ElfResourceSpec.Type.DATA),
            classified.resources.map { it.type })
        val symbolAttempts = classified.attempts.filter { it.child == 3 || it.child == 7 }
        assertEquals(2, symbolAttempts.size)
        assertTrue(
            symbolAttempts.all {
                it.state == SourceState.SYMBOL_AMBIGUOUS && it.code == "symbol.ambiguous"
            })
    }

    /** Verifies duplicate BTF candidates remain ambiguous when one payload is invalid. */
    @Test
    fun duplicateBtfCandidatesStayAmbiguousWhenOnePayloadIsInvalid() {
        val bytes = tinyElf()
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val btfName = h.getInt(64 + 2 * 64)
        h.putInt(64 + 6 * 64, btfName)
            .putLong(64 + 6 * 64 + 24, bytes.size.toLong() + 8)
            .putLong(64 + 6 * 64 + 32, 4)
        val classified = ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
        val btfAttempts = classified.attempts.filter { it.child == 2 || it.child == 6 }
        assertEquals(2, btfAttempts.size)
        assertTrue(
            btfAttempts.all { it.state == SourceState.BTF_AMBIGUOUS && it.code == "btf.ambiguous" })
        assertTrue(classified.resources.none { it.type == ElfResourceSpec.Type.BTF })
    }

    /**
     * Verifies a symbol table retains all linked extended-index companions by original section
     * index.
     */
    @Test
    fun symtabRetainsAllLinkedExtendedIndexCompanionsByOriginalIndex() {
        val classified =
            ElfVmlinuxResourceClassifier.classify(
                Bytes(tinyElf(shndxCompanions = true)), OperationCheckpoint())
        val symbol = classified.resources.single { it.type == ElfResourceSpec.Type.SYMBOLS }
        val support = symbol.support!!
        assertEquals(4, support.stringTable.index)
        assertEquals(1, support.stringTable.size)
        assertEquals(listOf(7, 8), support.sectionIndexTables.map { it.index })
        assertEquals(listOf(4L, 4L), support.sectionIndexTables.map { it.entrySize })
        assertEquals(listOf(4L, 4L), support.sectionIndexTables.map { it.size })
    }

    /**
     * Verifies compressed symbol tables and linked string tables report specific unsupported
     * reasons.
     */
    @Test
    fun compressedSymbolOrLinkedStringTableHasSpecificUnsupportedReason() {
        for (sectionIndex in listOf(3, 4)) {
            val bytes = tinyElf()
            ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(64 + sectionIndex * 64 + 8, 0x800)
            val classified =
                ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
            val attempt = classified.attempts.single { it.child == 3 }
            assertEquals(SourceState.FORMAT_UNSUPPORTED, attempt.state)
            assertEquals("symbol.elf_compressed_unsupported", attempt.code)
        }
        val compressedWithInvalidLink =
            tinyElf().also { bytes ->
                val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                h.putLong(64 + 3 * 64 + 8, 0x800).putInt(64 + 3 * 64 + 40, 99)
            }
        val mainPriority =
            ElfVmlinuxResourceClassifier.classify(
                    Bytes(compressedWithInvalidLink), OperationCheckpoint())
                .attempts
                .single { it.child == 3 }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, mainPriority.state)
        assertEquals(
            "symbol.elf_compressed_unsupported",
            mainPriority.code,
            "main section compression precedes companion link validation per §264")
    }

    /**
     * Verifies symbol-range and linked-type failures precede compression handling and preserve
     * sibling regions.
     */
    @Test
    fun symbolRangeAndLinkedTypeFailuresPrecedeCompressionAndDoNotHideSiblingRegions() {
        val invalidMain =
            tinyElf().also { bytes ->
                val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                h.putLong(64 + 3 * 64 + 8, 0x800).putLong(64 + 3 * 64 + 24, bytes.size.toLong() + 5)
            }
        val main = ElfVmlinuxResourceClassifier.classify(Bytes(invalidMain), OperationCheckpoint())
        val mainAttempt = main.attempts.single { it.child == 3 }
        assertEquals(SourceState.SOURCE_CORRUPT, mainAttempt.state)
        assertEquals("symbol.elf_corrupt", mainAttempt.code)
        assertTrue(main.resources.none { it.section.index == 5 })
        assertTrue(main.resources.any { it.type == ElfResourceSpec.Type.DATA })

        val invalidLink =
            tinyElf().also { bytes ->
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(64 + 3 * 64 + 40, 5)
            }
        val linked =
            ElfVmlinuxResourceClassifier.classify(Bytes(invalidLink), OperationCheckpoint())
        val linkedAttempt = linked.attempts.single { it.child == 3 }
        assertEquals(SourceState.SOURCE_CORRUPT, linkedAttempt.state)
        assertEquals("symbol.elf_corrupt", linkedAttempt.code)
        assertTrue(linked.resources.none { it.section.index == 5 })
        assertTrue(
            linked.resources.any { it.section.index == 6 && it.type == ElfResourceSpec.Type.DATA })

        val compressedWrongTypeLink =
            tinyElf().also { bytes ->
                val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                h.putInt(64 + 4 * 64 + 4, 1).putLong(64 + 4 * 64 + 8, 0x800)
            }
        val wrongType =
            ElfVmlinuxResourceClassifier.classify(
                Bytes(compressedWrongTypeLink), OperationCheckpoint())
        val wrongTypeAttempt = wrongType.attempts.single { it.child == 3 }
        assertEquals(SourceState.SOURCE_CORRUPT, wrongTypeAttempt.state)
        assertEquals("symbol.elf_corrupt", wrongTypeAttempt.code)
    }

    /** Verifies exact BTF selection reads only its bounded section-name window. */
    @Test
    fun exactBtfSelectorReadsOnlyItsBoundedNameWindow() {
        val bytes = tinyElf()
        val directory = ElfSectionDirectory.read(Bytes(bytes), OperationCheckpoint())
        val source = Bytes(bytes)
        val measured = ElfSectionDirectory.read(source, OperationCheckpoint())
        val btf = measured.sections[2]
        assertTrue(measured.hasExactName(btf, ".BTF", OperationCheckpoint()))
        val text = measured.sections[5]
        assertTrue(!measured.hasExactName(text, ".BTF", OperationCheckpoint()))
        val names = measured.sections[measured.nameTableIndex!!]
        val btfNameOffset = btf.nameOffset
        assertEquals(1, source.readOffsets[names.offset + btfNameOffset])
        assertEquals(1, source.readOffsets[names.offset + text.nameOffset])
        assertEquals(".BTF", directory.name(directory.sections[2], OperationCheckpoint()))
    }

    /** Verifies an oversized resource name fails only its child and preserves a valid sibling. */
    @Test
    fun oversizedResourceNameIsAChildFailureAndKeepsValidSibling() {
        val bytes = tinyElf()
        // Make section 5 a data sibling with a long name. Keep .symtab within the limit.
        ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(64 + 5 * 64 + 8, 2L)
            .putInt(
                64 + 5 * 64,
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(64 + 1 * 64))
            .putInt(64 + 6 * 64, 0)
        val classified =
            ElfVmlinuxResourceClassifier.classify(
                Bytes(bytes), OperationCheckpoint(), maxSectionNameChars = 8)
        val text = classified.attempts.single { it.child == 5 }
        assertEquals(SourceState.LIMIT_EXCEEDED, text.state)
        assertEquals("input.elf_section_name_limit", text.code)
        assertTrue(
            classified.resources.any {
                it.section.index == 6 && it.type == ElfResourceSpec.Type.DATA
            })
        assertTrue(classified.resources.any { it.type == ElfResourceSpec.Type.BTF })
        assertTrue(
            classified.resources.any { it.type == ElfResourceSpec.Type.SYMBOLS },
            "valid .symtab must remain available at the small test threshold")
    }

    /** Verifies a giant logical section name fails before string allocation. */
    @Test
    fun giantLogicalSectionNameFailsBeforeStringAllocation() {
        val image = tinyElf()
        val h = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        val shoff = 64
        val namesSection = shoff + 64
        val originalNamesOffset = h.getLong(namesSection + 24).toInt()
        val originalNamesSize = h.getLong(namesSection + 32).toInt()
        val originalNames =
            image.copyOfRange(originalNamesOffset, originalNamesOffset + originalNamesSize)
        val virtualNamesOffset = 1L shl 32
        val virtualNamesSize = Int.MAX_VALUE.toLong() + 4096
        val textHeader = shoff + 5 * 64
        val dataHeader = shoff + 6 * 64
        h.putLong(namesSection + 24, virtualNamesOffset)
            .putLong(namesSection + 32, virtualNamesSize)
            .putLong(textHeader + 8, 2L)
            .putInt(textHeader, 100)
            .putInt(dataHeader, 0)
        var maxRequested = 0
        val source =
            object : BoundedReader {
                override val size: Long = virtualNamesOffset + virtualNamesSize

                /** Reads the section payload range from the test reader. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    require(length > 0 && offset >= 0 && offset + length <= size)
                    maxRequested = maxOf(maxRequested, length)
                    val output = ByteArray(length)
                    if (offset >= virtualNamesOffset) {
                        val relative = offset - virtualNamesOffset
                        for (i in output.indices) {
                            val position = relative + i
                            output[i] =
                                when {
                                    position < originalNames.size -> originalNames[position.toInt()]
                                    position in 100L..108L -> 'q'.code.toByte()
                                    else -> 0
                                }
                        }
                    } else {
                        image.copyInto(output, 0, offset.toInt(), offset.toInt() + length)
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(output).asReadOnlyBuffer())
                }
            }
        val classified =
            ElfVmlinuxResourceClassifier.classify(
                source, OperationCheckpoint(), maxSectionNameChars = 8)
        val text = classified.attempts.single { it.child == 5 }
        assertEquals(SourceState.LIMIT_EXCEEDED, text.state)
        assertEquals("input.elf_section_name_limit", text.code)
        assertTrue(classified.resources.any { it.type == ElfResourceSpec.Type.SYMBOLS })
        assertTrue(classified.resources.any { it.type == ElfResourceSpec.Type.DATA })
        assertTrue(classified.resources.any { it.type == ElfResourceSpec.Type.BTF })
        assertEquals(64 * 1024, maxRequested, "name preflight remains bounded to one 64 KiB window")
    }

    /** Verifies strict BTF type-length alignment applies only to ELF section preparation. */
    @Test
    fun btfTypeLengthAlignmentIsStrictOnlyForElfSectionPreparation() {
        val bytes = ByteArray(27)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put(0, 0x9f.toByte())
            .put(1, 0xeb.toByte())
            .put(2, 1)
            .put(3, 0)
            .putInt(4, 24)
            .putInt(8, 0)
            .putInt(12, 2)
            .putInt(16, 2)
            .putInt(20, 1)
            .put(26, 0)
        val source = Bytes(bytes)
        assertTrue(
            ArtifactResolver.inspectBtfCandidate(source, 0, bytes.size.toLong(), 0)
                is ArtifactResolver.Candidate.Valid)
        assertTrue(
            ArtifactResolver.inspectBtfCandidate(
                source, 0, bytes.size.toLong(), 0, requireAlignedTypeLength = true)
                is ArtifactResolver.Candidate.Invalid)
    }

    /**
     * Verifies program-header bounds cover absent sections, width overflow, and payload overlap.
     */
    @Test
    fun programHeaderBoundsCoverNoSectionWidthOverflowAndPayloadOverlap() {
        val noSectionsBadWidth = ByteArray(128)
        val noSectionsHeader = ByteBuffer.wrap(noSectionsBadWidth).order(ByteOrder.LITTLE_ENDIAN)
        noSectionsHeader
            .put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(32, 64)
            .putShort(52, 64)
            .putShort(54, 55)
            .putShort(56, 1)
        val badWidth =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(noSectionsBadWidth), OperationCheckpoint())
            }
        assertEquals(SourceState.SOURCE_CORRUPT, badWidth.state)
        assertEquals("input.elf_corrupt", badWidth.reason)

        val overflow = ByteArray(128)
        val overflowHeader = ByteBuffer.wrap(overflow).order(ByteOrder.LITTLE_ENDIAN)
        overflowHeader
            .put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(32, Long.MAX_VALUE - 15)
            .putShort(52, 64)
            .putShort(54, 56)
            .putShort(56, 1)
        val overflowFailure =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(overflow), OperationCheckpoint())
            }
        assertEquals(SourceState.SOURCE_CORRUPT, overflowFailure.state)
        assertEquals("input.elf_corrupt", overflowFailure.reason)

        val overlap = tinyElf()
        val overlapHeader = ByteBuffer.wrap(overlap).order(ByteOrder.LITTLE_ENDIAN)
        val textOffset = overlapHeader.getLong(64 + 5 * 64 + 24)
        overlapHeader.putLong(32, textOffset).putShort(54, 56).putShort(56, 1)
        val overlapFailure =
            assertThrows(ElfSectionDirectory.Invalid::class.java) {
                ElfSectionDirectory.read(Bytes(overlap), OperationCheckpoint())
            }
        assertEquals(SourceState.SOURCE_CORRUPT, overlapFailure.state)
        assertEquals("input.elf_corrupt", overlapFailure.reason)
    }

    /** Verifies unsupported machine and flags are root-level format failures. */
    @Test
    fun unsupportedMachineAndFlagsAreRootFormatFailures() {
        for (mutate in
            listOf<(ByteArray) -> Unit>(
                { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(18, 62) },
                { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(48, 1) })) {
            val failure =
                assertThrows(ElfSectionDirectory.Invalid::class.java) {
                    ElfSectionDirectory.read(Bytes(tinyElf().also(mutate)), OperationCheckpoint())
                }
            assertEquals(SourceState.FORMAT_UNSUPPORTED, failure.state)
            assertEquals("input.format_unsupported", failure.reason)
        }
    }

    /** Verifies the BTF envelope rejects misaligned type lengths using shared validation rules. */
    @Test
    fun btfEnvelopeRejectsMisalignedTypeLengthUsingSharedRules() {
        val bytes = tinyElf()
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val btfOffset = h.getLong(64 + 2 * 64 + 24).toInt()
        h.putInt(btfOffset + 12, 2)
        val classified = ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
        val attempt = classified.attempts.single { it.child == 2 }
        assertEquals(SourceState.BTF_CORRUPT, attempt.state)
        assertEquals("btf.malformed", attempt.code)
        assertTrue(classified.resources.none { it.type == ElfResourceSpec.Type.BTF })
    }

    /** Verifies a null section payload is excluded from overlap-range checks. */
    @Test
    fun nullSectionPayloadDoesNotParticipateInOverlapRanges() {
        val bytes = tinyElf()
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val textOffset = h.getLong(64 + 5 * 64 + 24)
        h.putInt(64 + 6 * 64 + 4, 0)
            .putLong(64 + 6 * 64 + 24, textOffset)
            .putLong(64 + 6 * 64 + 32, 16)
        val classified = ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
        assertTrue(classified.attempts.none { it.child == 6 })
        assertTrue(classified.resources.none { it.section.index == 6 })
    }

    /** Verifies an unrelated invalid file-backed section retains its header-range attempt. */
    @Test
    fun unrelatedInvalidFileBackedSectionRetainsHeaderRangeAttempt() {
        val bytes = tinyElf()
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        h.putInt(64 + 6 * 64 + 4, 4)
            .putLong(64 + 6 * 64 + 24, bytes.size.toLong() + 1)
            .putLong(64 + 6 * 64 + 32, 8)
        val classified = ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
        val attempt = classified.attempts.single { it.child == 6 }
        assertEquals(SourceState.SOURCE_CORRUPT, attempt.state)
        assertEquals("input.elf_corrupt", attempt.code)
        assertEquals(64 + 6 * 64L, attempt.offset)
        assertEquals(64L, attempt.length)
    }

    /** Verifies allocation-region address overflow is reported as child-source corruption. */
    @Test
    fun allocRegionAddressOverflowIsAChildSourceCorruption() {
        val bytes = tinyElf()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(64 + 5 * 64 + 16, -8L)
        val classified = ElfVmlinuxResourceClassifier.classify(Bytes(bytes), OperationCheckpoint())
        val attempt = classified.attempts.single { it.child == 5 }
        assertEquals(SourceState.SOURCE_CORRUPT, attempt.state)
        assertEquals("input.elf_corrupt", attempt.code)
        assertTrue(classified.resources.none { it.section.index == 5 })
    }

    /** Builds a minimal ELF fixture with optional BTF-as-symbol-table behavior. */
    private fun tinyElf(
        btfAsSymtab: Boolean = false,
        duplicateSymtab: Boolean = false,
        shndxCompanions: Boolean = false
    ): ByteArray {
        val includedNames =
            listOf("", ".shstrtab", ".BTF", ".symtab", ".strtab", ".text", ".data") +
                (if (duplicateSymtab) listOf(".symtab2") else emptyList()) +
                (if (shndxCompanions) listOf(".shndx1", ".shndx2") else emptyList())
        val names =
            ByteArrayOutputStream()
                .also { out ->
                    includedNames.forEach { value ->
                        if (value.isNotEmpty()) out.write(value.toByteArray(Charsets.ISO_8859_1))
                        out.write(0)
                    }
                }
                .toByteArray()
        val nameOffset =
            includedNames.associateWith { value ->
                if (value.isEmpty()) 0
                else
                    names.indices.first { start ->
                        start + value.length < names.size &&
                            names
                                .copyOfRange(start, start + value.length)
                                .toString(Charsets.ISO_8859_1) == value &&
                            names[start + value.length] == 0.toByte()
                    }
            }
        val count = includedNames.size
        val shoff = 64
        val nameFileOffset = shoff + count * 64
        var cursor = nameFileOffset + names.size
        val btfOffset = cursor
        cursor += 25
        val symOffset = cursor
        cursor += 24
        val stringOffset = cursor
        cursor++
        val textOffset = cursor
        cursor += 16
        val dataOffset = cursor
        cursor += 16
        val extraSymOffset = cursor
        if (duplicateSymtab) cursor += 24
        val companion1Offset = cursor
        if (shndxCompanions) cursor += 4
        val companion2Offset = cursor
        if (shndxCompanions) cursor += 4
        val bytes = ByteArray(cursor)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put(0, 0x7f.toByte())
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
        b.put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 3)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, shoff.toLong())
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, count.toShort())
            .putShort(62, 1)
        putSection(
            b,
            shoff,
            1,
            nameOffset.getValue(".shstrtab"),
            3,
            0,
            0,
            nameFileOffset.toLong(),
            names.size.toLong(),
            0,
            0,
            1,
            0)
        putSection(
            b,
            shoff,
            2,
            nameOffset.getValue(".BTF"),
            if (btfAsSymtab) 2 else 1,
            2,
            0,
            btfOffset.toLong(),
            25,
            0,
            0,
            1,
            0)
        putSection(
            b,
            shoff,
            3,
            nameOffset.getValue(".symtab"),
            2,
            0,
            0,
            symOffset.toLong(),
            24,
            4,
            0,
            8,
            24)
        putSection(
            b,
            shoff,
            4,
            nameOffset.getValue(".strtab"),
            3,
            0,
            0,
            stringOffset.toLong(),
            1,
            0,
            0,
            1,
            0)
        putSection(
            b,
            shoff,
            5,
            nameOffset.getValue(".text"),
            1,
            6,
            0x1000,
            textOffset.toLong(),
            16,
            0,
            0,
            4,
            0)
        putSection(
            b,
            shoff,
            6,
            nameOffset.getValue(".data"),
            1,
            2,
            0x2000,
            dataOffset.toLong(),
            16,
            0,
            0,
            4,
            0)
        if (duplicateSymtab)
            putSection(
                b,
                shoff,
                7,
                nameOffset.getValue(".symtab2"),
                2,
                0,
                0,
                extraSymOffset.toLong(),
                24,
                4,
                0,
                8,
                24)
        val companionBase = if (duplicateSymtab) 8 else 7
        if (shndxCompanions) {
            putSection(
                b,
                shoff,
                companionBase,
                nameOffset.getValue(".shndx1"),
                18,
                0,
                0,
                companion1Offset.toLong(),
                4,
                3,
                0,
                4,
                4)
            putSection(
                b,
                shoff,
                companionBase + 1,
                nameOffset.getValue(".shndx2"),
                18,
                0,
                0,
                companion2Offset.toLong(),
                4,
                3,
                0,
                4,
                4)
        }
        b.position(nameFileOffset).put(names)
        b.put(btfOffset, 0x9f.toByte())
            .put(btfOffset + 1, 0xeb.toByte())
            .put(btfOffset + 2, 1.toByte())
            .putInt(btfOffset + 4, 24)
            .putInt(btfOffset + 8, 0)
            .putInt(btfOffset + 12, 0)
            .putInt(btfOffset + 16, 0)
            .putInt(btfOffset + 20, 1)
            .put(btfOffset + 24, 0.toByte())
        return bytes
    }

    /** Writes a section header with the supplied ELF fields into a table entry. */
    private fun putSection(
        b: ByteBuffer,
        table: Int,
        index: Int,
        name: Int,
        type: Int,
        flags: Long,
        address: Long,
        offset: Long,
        size: Long,
        link: Int,
        info: Int,
        align: Long,
        entrySize: Long
    ) {
        val p = table + index * 64
        b.putInt(p, name)
            .putInt(p + 4, type)
            .putLong(p + 8, flags)
            .putLong(p + 16, address)
            .putLong(p + 24, offset)
            .putLong(p + 32, size)
            .putInt(p + 40, link)
            .putInt(p + 44, info)
            .putLong(p + 48, align)
            .putLong(p + 56, entrySize)
    }
}
