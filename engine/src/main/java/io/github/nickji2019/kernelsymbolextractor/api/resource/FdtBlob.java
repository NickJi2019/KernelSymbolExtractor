package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * A bounded FDT view borrowed from a {@link PreparedResources} owner.
 */
public final class FdtBlob implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final long sourceOffset;
    private final Integer childIndex;
    private final DtboEntry dtboEntry;
    FdtBlob(PreparedResources owner, ResourceOrigin origin, long size, long sourceOffset,
            Integer childIndex, DtboEntry dtboEntry) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        if (size < 40 || sourceOffset < 0 || sourceOffset > Long.MAX_VALUE - size)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "size");
        if (childIndex != null && childIndex < 0) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "childIndex");
        this.size = size;
        this.sourceOffset = sourceOffset;
        this.childIndex = childIndex;
        this.dtboEntry = dtboEntry;
    }

    @Override
    public ResourceOrigin origin() {
        return origin;
    }

    @Override
    public long size() {
        return size;
    }

    public OptionalInt childIndex() {
        return childIndex == null ? OptionalInt.empty() : OptionalInt.of(childIndex);
    }

    public Optional<DtboEntry> dtboEntry() {
        return Optional.ofNullable(dtboEntry);
    }

    PreparedResources owner() {
        return owner;
    }

    long sourceOffset() {
        return sourceOffset;
    }

    @Override
    public ByteChunk readFully(long offset, int length) throws IOException {
        return owner.readResource(sourceOffset, size, offset, length);
    }

    /**
     * DT table entry metadata used by callers to select an overlay.
     *
     * @param declaredSize container-declared entry byte count, including padding
     * @param id           unsigned 32-bit entry identifier, zero-extended to long
     * @param revision     unsigned 32-bit entry revision, zero-extended to long
     * @param custom       exactly four unsigned 32-bit words in source order, zero-extended to long
     */
    public record DtboEntry(long declaredSize, long id, long revision, List<Long> custom) {
        public DtboEntry {
            u32(declaredSize, "declaredSize");
            u32(id, "id");
            u32(revision, "revision");
            List<Long> supplied = ModelSupport.require(custom, "custom");
            if (supplied.size() != 4) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "custom");
            for (Long word : supplied) {
                if (word == null) throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_FIELD, "custom");
                u32(word, "custom");
            }
            custom = List.copyOf(supplied);
        }

        private static void u32(long value, String field) {
            if (value < 0 || value > 0xffff_ffffL) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        }
    }
}
