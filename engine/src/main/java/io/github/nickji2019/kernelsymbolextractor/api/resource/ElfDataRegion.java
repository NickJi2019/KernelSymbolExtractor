package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/**
 * Bounded file-backed ELF data section view.
 */
public final class ElfDataRegion implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final int sectionIndex, elfMachine;
    private final String sectionName;
    private final Endianness endianness;
    private final UInt64 sectionVirtualAddress;
    private final long sourceOffset;

    ElfDataRegion(PreparedResources owner, ResourceOrigin origin, long size, int sectionIndex,
                  String sectionName, int elfMachine, Endianness endianness, UInt64 address, long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.sectionIndex = sectionIndex;
        this.sectionName = ModelSupport.require(sectionName, "sectionName");
        this.elfMachine = elfMachine;
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sectionVirtualAddress = ModelSupport.require(address, "sectionVirtualAddress");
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

    public UInt64 sectionVirtualAddress() {
        return sectionVirtualAddress;
    }

    public ByteChunk readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }

    PreparedResources owner() {
        return owner;
    }

    long sourceOffset() {
        return sourceOffset;
    }

}
