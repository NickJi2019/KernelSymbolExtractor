/*
 * Represents an embedded kallsyms table view within an ARM64 image.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;
import java.util.List;

/**
 * Structurally located, discontiguous kallsyms regions in one prepared Image. Reads use parent
 * Image coordinates; {@link #regions()} identifies the actual table pieces, not a contiguous slice.
 */
public final class EmbeddedKallsymsTable implements KernelResource {
    private final Arm64Image image;
    private final long symbolCount;
    private final Encoding encoding;
    private final List<EvidenceLocation.ArtifactByteRange> regions;
    private final int ordinal;

    /** Creates an embedded table descriptor from symbol count, encoding and byte regions. */
    EmbeddedKallsymsTable(
            Arm64Image image,
            long symbolCount,
            Encoding encoding,
            List<EvidenceLocation.ArtifactByteRange> regions,
            Object parserMetadata) {
        this.image = ModelSupport.require(image, "image");
        if (symbolCount < 1)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "symbolCount");
        this.symbolCount = symbolCount;
        this.encoding = ModelSupport.require(encoding, "encoding");
        this.regions = ModelSupport.copyList(regions, "regions");
        this.ordinal = image.owner().symbolOrdinal(
                image, ModelSupport.require(parserMetadata, "parserMetadata"));
        for (var range : this.regions) {
            long start = range.offset().toBits(), count = range.length().toBits();
            if (start < 0 || count < 1 || start > image.size() || count > image.size() - start)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "regions");
        }
    }

    /**
     * Returns the image containing this embedded table.
     *
     * @return ARM64 image containing the table
     */
    public Arm64Image image() {
        return image;
    }

    /**
     * Returns the number of symbols represented by this table.
     *
     * @return number of symbols in the table
     */
    public long symbolCount() {
        return symbolCount;
    }

    /**
     * Returns the encoding used for the embedded symbol names.
     *
     * @return encoding of the embedded table
     */
    public Encoding encoding() {
        return encoding;
    }

    /**
     * Returns the byte regions that hold this embedded table's data.
     *
     * @return artifact byte ranges containing the table
     */
    public List<EvidenceLocation.ArtifactByteRange> regions() {
        return regions;
    }

    /**
     * Returns the origin of the image containing this table.
     *
     * @return resource origin and source coordinates
     */
    public ResourceOrigin origin() {
        return image.origin();
    }

    /**
     * Returns the byte size of the containing image.
     *
     * @return byte size of the containing image
     */
    public long size() {
        return image.size();
    }

    /**
     * Reads a bounded byte range from the containing image.
     *
     * @param offset byte offset within the containing image
     * @param length number of bytes to read
     * @return requested bytes from the containing image
     * @throws IOException I/O failure while reading the containing image
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        return image.readFully(offset, length);
    }

    /** Physical position in the parent index, or -1 for a standalone legacy bridge entry. */
    int ordinal() {
        return ordinal;
    }

    /** Names supported encodings for embedded kallsyms symbol names. */
    public enum Encoding {
        /** The embedded kallsyms table uses the older absolute-address encoding. */
        OLD_ABSOLUTE,
        /** The embedded kallsyms table uses the older relative-address encoding. */
        OLD_RELATIVE,
        /** The embedded kallsyms table uses the older per-CPU address encoding. */
        OLD_PERCPU,
        /** The embedded kallsyms table uses the newer absolute-address encoding. */
        NEW_ABSOLUTE,
        /** The embedded kallsyms table uses the newer relative-address encoding. */
        NEW_RELATIVE,
        /** The embedded kallsyms table uses the newer per-CPU address encoding. */
        NEW_PERCPU
    }
}
