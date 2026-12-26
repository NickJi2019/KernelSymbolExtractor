package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A module symbol coordinate expressed within one named ELF section.
 */
public record SectionRelativeAddress(String sectionName, UInt64 offset) {
    public SectionRelativeAddress {
        ModelSupport.requireSymbolText(sectionName, "sectionName");
        ModelSupport.require(offset, "offset");
    }
}
