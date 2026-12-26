package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;

/**
 * One source record, retaining only metadata that its format can prove.
 */
public record SymbolRecord(String name, UInt64 address, AddressSpace addressSpace,
                           SymbolCategory category, Optional<String> rawType, Optional<String> binding,
                           Optional<String> section, Optional<UInt64> size, EvidenceLocation location,
                           Optional<Integer> elfType, Optional<Integer> elfSectionIndex) {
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
        elfType.ifPresent(value -> {
            if (value < 0 || value > 15) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "elfType");
        });
        elfSectionIndex.ifPresent(value -> {
            if (value < 0 || value > 0xffff) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "elfSectionIndex");
        });
    }
}
