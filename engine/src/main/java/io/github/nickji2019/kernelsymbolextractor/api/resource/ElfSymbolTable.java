package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/**
 * Bounded ELF SHT_SYMTAB view. Companion sections remain private implementation metadata.
 */
public final class ElfSymbolTable implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final int sectionIndex, elfMachine;
    private final String sectionName;
    private final Endianness endianness;
    private final long sourceOffset;

    ElfSymbolTable(PreparedResources owner, ResourceOrigin origin, long size, int sectionIndex,
                   String sectionName, int elfMachine, Endianness endianness, long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.sectionIndex = sectionIndex;
        this.sectionName = ModelSupport.require(sectionName, "sectionName");
        this.elfMachine = elfMachine;
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = sourceOffset;
    }

    public ResourceOrigin origin() {
        return origin;
    }

    public long size() {
        return size;
    }

    public int sectionIndex() {
        return sectionIndex;
    }

    public String sectionName() {
        return sectionName;
    }

    public int elfMachine() {
        return elfMachine;
    }

    public Endianness endianness() {
        return endianness;
    }

    public AddressSpace addressSpace() {
        return AddressSpace.STATIC_VIRTUAL;
    }

    PreparedResources owner() {
        return owner;
    }

    long sourceOffset() {
        return sourceOffset;
    }

    public ByteChunk readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }
}
