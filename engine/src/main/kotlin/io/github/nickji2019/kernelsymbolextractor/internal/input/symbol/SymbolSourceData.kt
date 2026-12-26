/*
 * Defines internal symbol records and the state returned by symbol-source readers.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolRecord

/**
 * Stores one decoded symbol with its address, classification, evidence location, and optional
 * metadata.
 */
internal data class SymbolEntry(
    val name: String,
    val address: Long,
    val type: Char,
    val location: EvidenceLocation,
    val supports: List<SupportObservation> = emptyList(),
    val absolute: Boolean = false,
    val category: SymbolCategory = textCategory(type),
    val binding: String? = null,
    val section: String? = null,
    val size: Long? = null,
    val rawType: String? = type.toString(),
    val elfType: Int? = null,
    val elfSectionIndex: Int? = null,
) {
    /** Converts this entry into the public symbol record for the requested address space. */
    fun record(space: AddressSpace): SymbolRecord =
        SymbolRecord(
            name,
            UInt64.fromBits(address),
            space,
            category,
            java.util.Optional.ofNullable(rawType),
            java.util.Optional.ofNullable(binding),
            java.util.Optional.ofNullable(section),
            java.util.Optional.ofNullable(size?.let(UInt64::fromBits)),
            location,
            java.util.Optional.ofNullable(elfType),
            java.util.Optional.ofNullable(elfSectionIndex))
}

/** Maps a text symbol type character to its broad symbol category. */
internal fun textCategory(type: Char): SymbolCategory =
    when (type) {
        'T',
        't' -> SymbolCategory.FUNCTION
        'D',
        'd',
        'B',
        'b',
        'R',
        'r' -> SymbolCategory.DATA
        'A',
        'a' -> SymbolCategory.ABSOLUTE
        else -> SymbolCategory.OTHER
    }

/** Carries source status, format, address space, conversion history, and decoded symbol entries. */
internal data class SymbolSourceData(
    val state: SourceState,
    val reason: String,
    val format: DetectedFormat,
    val sourceSize: Long?,
    val sourceKind: SourceKind,
    val addressSpace: AddressSpace,
    val entries: List<SymbolEntry> = emptyList(),
    val steps: List<ArtifactConversionStep> = emptyList(),
)

/** Represents a symbol parsing problem with its source state and stable reason code. */
internal class SymbolProblem(val state: SourceState, val reason: String) : RuntimeException()
