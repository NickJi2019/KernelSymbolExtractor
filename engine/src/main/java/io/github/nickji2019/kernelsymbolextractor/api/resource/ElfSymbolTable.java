/*
 * Represents an ELF symbol table and its associated string-table access.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/** Bounded ELF SHT_SYMTAB view. Companion sections remain private implementation metadata. */
public final class ElfSymbolTable implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final int sectionIndex, elfMachine;
    private final String sectionName;
    private final Endianness endianness;
    private final long sourceOffset;

    /** Creates an ELF symbol-table view with section, machine, byte-order and source metadata. */
    ElfSymbolTable(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int elfMachine,
            Endianness endianness,
            long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.sectionIndex = sectionIndex;
        this.sectionName = ModelSupport.require(sectionName, "sectionName");
        this.elfMachine = elfMachine;
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = sourceOffset;
    }

    /**
     * Returns the origin of this ELF symbol table.
     *
     * @return resource origin and source coordinates
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * Returns the symbol table's byte size.
     *
     * @return symbol table size in bytes
     */
    public long size() {
        return size;
    }

    /**
     * Returns the symbol table section index.
     *
     * @return zero-based ELF section index
     */
    public int sectionIndex() {
        return sectionIndex;
    }

    /**
     * Returns the symbol table section name.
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
     * @return byte order of the symbol table
     */
    public Endianness endianness() {
        return endianness;
    }

    /**
     * Returns the address space used for symbol addresses in this table.
     *
     * @return address space of the symbols
     */
    public AddressSpace addressSpace() {
        return AddressSpace.STATIC_VIRTUAL;
    }

    /** Returns the owner responsible for this resource's reads and lifetime. */
    PreparedResources owner() {
        return owner;
    }

    /** Returns this table's offset within its root source. */
    long sourceOffset() {
        return sourceOffset;
    }

    /**
     * Reads exactly the requested table byte range or throws on invalid or failed reads.
     *
     * @param offset byte offset within the ELF symbol table
     * @param length number of bytes to read
     * @return requested bytes from the symbol table
     * @throws IOException I/O failure while reading the symbol table
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }
}
