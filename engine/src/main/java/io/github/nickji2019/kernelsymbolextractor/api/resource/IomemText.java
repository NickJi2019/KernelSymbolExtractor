package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/**
 * Borrowed saved /proc/iomem text. Labels do not establish a kernel load address.
 */
public final class IomemText implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;

    IomemText(PreparedResources owner, ResourceOrigin origin, long size) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
    }

    public ResourceOrigin origin() {
        return origin;
    }

    public long size() {
        return size;
    }

    public ByteChunk readFully(long offset, int length) throws IOException {
        return owner.readResource(0, size, offset, length);
    }

    PreparedResources owner() {
        return owner;
    }
}
