package io.github.nickji2019.kernelsymbolextractor.api;

import java.io.IOException;

/** Borrowed, bounded read-only view owned by a {@link PreparedResources} lease. */
public sealed interface KernelResource permits Arm64Image, BtfTable, SymbolText,
        ElfSymbolTable, ElfCodeRegion, ElfDataRegion, FdtBlob {
    ResourceOrigin origin();
    long size();
    ByteChunk readFully(long offset, int length) throws IOException;
}
