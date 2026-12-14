package io.github.nickji2019.kernelsymbolextractor.api;

import java.io.IOException;

/** Prepared ARM64 Linux Image view; its lifetime is bounded by its owner. */
public final class Arm64Image implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final UInt64 declaredImageSize;
    private final Endianness endianness;
    private final long sourceOffset;

    Arm64Image(PreparedResources owner, ResourceOrigin origin, long size,
            UInt64 declaredImageSize, Endianness endianness, long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.declaredImageSize = declaredImageSize;
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = sourceOffset;
    }
    public ResourceOrigin origin() { return origin; }
    public long size() { return size; }
    public UInt64 declaredImageSize() { return declaredImageSize; }
    public Endianness endianness() { return endianness; }
    public ByteChunk readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }
    PreparedResources owner() { return owner; }
    long sourceOffset() { return sourceOffset; }
}
