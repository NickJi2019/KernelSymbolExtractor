/*
 * Represents an ARM64 kernel image resource prepared for bounded reads.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;

/** Prepared ARM64 Linux Image view; its lifetime is bounded by its owner. */
public final class Arm64Image implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final UInt64 declaredImageSize;
    private final Endianness endianness;
    private final long sourceOffset;
    private Object embeddedKallsymsIndex;

    /** Creates an image view with declared image metadata and source coordinates. */
    Arm64Image(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            UInt64 declaredImageSize,
            Endianness endianness,
            long sourceOffset) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.declaredImageSize = declaredImageSize;
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = sourceOffset;
    }

    /**
     * Returns the origin from which the image resource was prepared.
     *
     * @return resource origin and source coordinates
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * Returns the image resource's byte size.
     *
     * @return resource size in bytes
     */
    public long size() {
        return size;
    }

    /**
     * Returns the image's declared byte size from its header.
     *
     * @return image size declared by the image header
     */
    public UInt64 declaredImageSize() {
        return declaredImageSize;
    }

    /**
     * Returns the byte order used to interpret image structures.
     *
     * @return byte order of the image
     */
    public Endianness endianness() {
        return endianness;
    }

    /**
     * Reads exactly the requested image byte range or throws on invalid or failed reads.
     *
     * @param offset byte offset in the resource
     * @param length byte length of the requested data
     * @return requested bytes from the image
     * @throws IOException I/O failure while reading the image bytes
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }

    /** Returns cached metadata for the embedded kallsyms index, if one was computed. */
    synchronized Object embeddedKallsymsIndex() {
        return embeddedKallsymsIndex;
    }

    /** Stores metadata for the embedded kallsyms index associated with this image. */
    synchronized void embeddedKallsymsIndex(Object index) {
        if (embeddedKallsymsIndex != null)
            throw new IllegalStateException("embedded index already set");
        embeddedKallsymsIndex = ModelSupport.require(index, "index");
    }

    /** Returns the owner that manages this resource's reads and lifetime. */
    PreparedResources owner() {
        return owner;
    }

    /** Returns this image's offset within its root source. */
    long sourceOffset() {
        return sourceOffset;
    }
}
