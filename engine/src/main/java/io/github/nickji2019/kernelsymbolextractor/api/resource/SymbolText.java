/*
 * Represents text containing kernel symbols and its declared address space.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/** Prepared bounded symbol text view; its lifetime is bounded by its owner. */
public final class SymbolText implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final AddressSpace addressSpace;
    private final long sourceOffset;

    /** Creates a symbol text resource with its owner, origin, size and source offset. */
    SymbolText(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            AddressSpace addressSpace,
            long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.addressSpace = ModelSupport.require(addressSpace, "addressSpace");
        this.sourceOffset = sourceOffset;
    }

    /**
     * @return provenance for the complete source text
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * @return bytes available from this source
     */
    public long size() {
        return size;
    }

    /**
     * Identifies the coordinate system used to interpret symbol addresses.
     *
     * @return the address coordinates declared by the caller-selected source route
     */
    public AddressSpace addressSpace() {
        return addressSpace;
    }

    /** Returns the owner responsible for this resource's reads and lifetime. */
    PreparedResources owner() {
        return owner;
    }

    /** Returns this text resource's offset within its root source. */
    long sourceOffset() {
        return sourceOffset;
    }

    /**
     * Reads an owned immutable block from this text.
     *
     * @param offset offset within this text
     * @param length requested byte count
     * @return the requested bytes
     * @throws IOException if the source read fails or violates its contract
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }
}
