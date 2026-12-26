/*
 * Represents an address as an offset relative to a named section.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A module symbol coordinate expressed within one named ELF section.
 *
 * @param sectionName name of the ELF section
 * @param offset byte offset
 */
public record SectionRelativeAddress(String sectionName, UInt64 offset) {
    /**
     * Requires a valid section name and an unsigned offset within that section's address domain.
     */
    public SectionRelativeAddress {
        ModelSupport.requireSymbolText(sectionName, "sectionName");
        ModelSupport.require(offset, "offset");
    }
}
