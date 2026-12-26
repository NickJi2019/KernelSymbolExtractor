/*
 * Carries a symbol's name, address, category and size metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;

/**
 * One source record, retaining only metadata that its format can prove.
 *
 * @param name symbol or member name
 * @param address address associated with the symbol or region
 * @param addressSpace address space of the symbol or region
 * @param category symbol category
 * @param rawType raw symbol type character
 * @param binding ELF symbol binding
 * @param section symbol section name
 * @param size byte size of the symbol when known
 * @param location location of the evidence in its source
 * @param elfType ELF symbol type value
 * @param elfSectionIndex ELF section index for the symbol
 */
public record SymbolRecord(
        String name,
        UInt64 address,
        AddressSpace addressSpace,
        SymbolCategory category,
        Optional<String> rawType,
        Optional<String> binding,
        Optional<String> section,
        Optional<UInt64> size,
        EvidenceLocation location,
        Optional<Integer> elfType,
        Optional<Integer> elfSectionIndex) {
    /** Validates and stores a symbol record and its address metadata. */
    public SymbolRecord {
        ModelSupport.requireSymbolText(name, "name");
        ModelSupport.require(address, "address");
        ModelSupport.require(addressSpace, "addressSpace");
        ModelSupport.require(category, "category");
        ModelSupport.require(rawType, "rawType");
        ModelSupport.require(binding, "binding");
        ModelSupport.require(section, "section");
        ModelSupport.require(size, "size");
        ModelSupport.require(location, "location");
        ModelSupport.require(elfType, "elfType");
        ModelSupport.require(elfSectionIndex, "elfSectionIndex");
        elfType.ifPresent(
                value -> {
                    if (value < 0 || value > 15)
                        throw new ModelConstructionException(
                                ModelConstructionException.Reason.INVALID_VALUE, "elfType");
                });
        elfSectionIndex.ifPresent(
                value -> {
                    if (value < 0 || value > 0xffff)
                        throw new ModelConstructionException(
                                ModelConstructionException.Reason.INVALID_VALUE, "elfSectionIndex");
                });
    }
}
