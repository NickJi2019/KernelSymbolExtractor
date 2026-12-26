package io.github.nickji2019.kernelsymbolextractor.api.resource;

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
    private final Object parserMetadata;
    EmbeddedKallsymsTable(Arm64Image image, long symbolCount, Encoding encoding,
                          List<EvidenceLocation.ArtifactByteRange> regions, Object parserMetadata) {
        this.image = ModelSupport.require(image, "image");
        if (symbolCount < 1)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "symbolCount");
        this.symbolCount = symbolCount;
        this.encoding = ModelSupport.require(encoding, "encoding");
        this.regions = ModelSupport.copyList(regions, "regions");
        this.parserMetadata = ModelSupport.require(parserMetadata, "parserMetadata");
        for (var range : this.regions) {
            long start = range.offset().toBits(), count = range.length().toBits();
            if (start < 0 || count < 1 || start > image.size() || count > image.size() - start)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "regions");
        }
    }

    public Arm64Image image() {
        return image;
    }

    public long symbolCount() {
        return symbolCount;
    }

    public Encoding encoding() {
        return encoding;
    }

    public List<EvidenceLocation.ArtifactByteRange> regions() {
        return regions;
    }

    public ResourceOrigin origin() {
        return image.origin();
    }

    public long size() {
        return image.size();
    }

    public ByteChunk readFully(long offset, int length) throws IOException {
        return image.readFully(offset, length);
    }

    Object parserMetadata() {
        return parserMetadata;
    }

    public enum Encoding {OLD_ABSOLUTE, OLD_RELATIVE, OLD_PERCPU, NEW_ABSOLUTE, NEW_RELATIVE, NEW_PERCPU}
}
