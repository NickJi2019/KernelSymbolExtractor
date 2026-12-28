/*
 * Represents a bounded data section extracted from an ELF image.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/** Bounded file-backed ELF data section view. */
public final class ElfDataRegion implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final int sectionIndex, elfMachine;
    private final String sectionName;
    private final Endianness endianness;
    private final UInt64 sectionVirtualAddress;
    private final long sourceOffset;

    /** Creates an ELF data-region view with section identity, address and source coordinates. */
    ElfDataRegion(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int elfMachine,
            Endianness endianness,
            UInt64 address,
            long sourceOffset) {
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

    /**
     * Returns the origin of the extracted ELF data region.
     *
     * @return resource origin and source coordinates
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * Returns the region's byte size.
     *
     * @return data region size in bytes
     */
    public long size() {
        return size;
    }

    /**
     * Returns the section index in the ELF file.
     *
     * @return zero-based ELF section index
     */
    public int sectionIndex() {
        return sectionIndex;
    }

    /**
     * Returns the ELF section name.
     *
     * @return ELF section name
     */
    public String sectionName() {
        return sectionName;
    }

    /**
     * Returns the ELF machine identifier.
     *
     * @return ELF machine type
     */
    public int elfMachine() {
        return elfMachine;
    }

    /**
     * Returns the byte order declared by the ELF file.
     *
     * @return byte order of the data region
     */
    public Endianness endianness() {
        return endianness;
    }

    /**
     * Returns the section's virtual address.
     *
     * @return virtual address of the ELF section
     */
    public UInt64 sectionVirtualAddress() {
        return sectionVirtualAddress;
    }

    /**
     * Reads exactly the requested section byte range or throws on invalid or failed reads.
     *
     * @param offset byte offset within the ELF data region
     * @param length number of bytes to read
     * @return requested bytes from the data region
     * @throws IOException I/O failure while reading the data region
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }

    /** Returns the owner responsible for this resource's reads and lifetime. */
    PreparedResources owner() {
        return owner;
    }

    /** Returns this region's offset within its root source. */
    long sourceOffset() {
        return sourceOffset;
    }
}
