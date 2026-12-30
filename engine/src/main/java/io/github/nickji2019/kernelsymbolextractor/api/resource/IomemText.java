/*
 * Represents text describing physical memory ranges from a kernel resource.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/** Borrowed saved /proc/iomem text. Labels do not establish a kernel load address. */
public final class IomemText implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;

    /** Creates an iomem text view owned by the prepared resource set. */
    IomemText(PreparedResources owner, ResourceOrigin origin, long size) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
    }

    /**
     * Returns the origin of this text resource.
     *
     * @return resource origin and source coordinates
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * Returns the text resource's byte size.
     *
     * @return text size in bytes
     */
    public long size() {
        return size;
    }

    /**
     * Reads exactly the requested text range or throws on invalid or failed reads.
     *
     * @param offset byte offset within the text resource
     * @param length number of bytes to read
     * @return requested bytes from the text resource
     * @throws IOException I/O failure while reading the text resource
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return owner.readResource(0, size, offset, length);
    }

    /** Returns the owner responsible for this resource's reads and lifetime. */
    PreparedResources owner() {
        return owner;
    }
}
