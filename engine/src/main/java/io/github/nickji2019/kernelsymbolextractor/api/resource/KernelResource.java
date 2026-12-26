/*
 * Defines the common metadata and bounded read interface for prepared kernel resources.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.io.IOException;

/**
 * Borrowed, bounded read-only view owned by a {@link PreparedResources} lease. Keep that owner open
 * while reading or passing a resource to a blocking analysis call.
 */
public sealed interface KernelResource
        permits Arm64Image,
                BtfTable,
                SymbolText,
                ElfSymbolTable,
                ElfDataRegion,
                FdtBlob,
                IomemText,
                EmbeddedKallsymsTable {
    /**
     * Describes where the prepared view came from.
     *
     * @return provenance and conversion history for this resource view
     */
    ResourceOrigin origin();

    /**
     * Reports the extent available for bounded reads.
     *
     * @return the number of bytes in this view
     */
    long size();

    /**
     * Reads one bounded range from this view.
     *
     * @param offset byte offset from the start of this view
     * @param length number of bytes to read, from 1 through {@link ByteChunk#MAX_BYTES}
     * @return the requested bytes
     * @throws IOException if the backing source or preparation resource cannot be read
     * @throws IllegalArgumentException if the range is outside this view
     */
    ByteChunk readFully(long offset, int length) throws IOException;
}
