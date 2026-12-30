/*
 * Represents a parsed BTF table resource, including composite views assembled from fragments.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/** Prepared bounded BTF table view; its lifetime is bounded by its owner. */
public final class BtfTable implements KernelResource {
    private final PreparedResources owner;
    private final ResourceOrigin origin;
    private final long size;
    private final BtfTarget target;
    private final Endianness endianness;
    private final long sourceOffset;
    private final int sectionIndex;
    private final CompositeOrigin compositeOrigin;

    /** Creates a BTF table view with its source coordinates, target and section identity. */
    BtfTable(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            long sourceOffset,
            int sectionIndex) {
        this.owner = ModelSupport.require(owner, "owner");
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.target = ModelSupport.require(target, "target");
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = sourceOffset;
        this.sectionIndex = sectionIndex;
        this.compositeOrigin = null;
    }

    /** Creates a BTF table backed by ordered source fragments. */
    private BtfTable(
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            List<FragmentOrigin> fragments) {
        this.owner = null;
        this.origin = ModelSupport.require(origin, "origin");
        this.size = size;
        this.target = ModelSupport.require(target, "target");
        this.endianness = ModelSupport.require(endianness, "endianness");
        this.sourceOffset = -1;
        this.sectionIndex = -1;
        this.compositeOrigin = new CompositeOrigin(size, fragments);
    }

    /**
     * Composes explicit leaf ranges into one logical BTF view. The caller declares that every
     * fragment belongs to the same logical BTF and target. Gaps remain unreadable; this method does
     * not infer source identity.
     *
     * @param target caller-declared BTF target
     * @param endianness byte order declared for the logical table
     * @param logicalSize total logical byte length, including any gaps
     * @param fragments ordered, non-overlapping logical leaf ranges
     * @return the immutable logical table view
     * @throws IllegalArgumentException if a source, range, order, or overlap is invalid
     */
    public static BtfTable compose(
            BtfTarget target, Endianness endianness, long logicalSize, List<Fragment> fragments) {
        ModelSupport.require(target, "target");
        ModelSupport.require(endianness, "endianness");
        List<Fragment> input = List.copyOf(ModelSupport.require(fragments, "fragments"));
        if (logicalSize < 0 || input.isEmpty())
            throw new IllegalArgumentException("logicalSize/fragments");
        ArrayList<FragmentOrigin> mapped = new ArrayList<>(input.size());
        long previousLogicalEnd = 0;
        for (int index = 0; index < input.size(); index++) {
            Fragment fragment = input.get(index);
            if (fragment.sourceOffset() < 0
                    || fragment.logicalOffset() < 0
                    || fragment.length() <= 0
                    || fragment.sourceOffset() > Long.MAX_VALUE - fragment.length()
                    || fragment.logicalOffset() > Long.MAX_VALUE - fragment.length())
                throw new IllegalArgumentException("fragment range");
            if (index > 0 && fragment.logicalOffset() < previousLogicalEnd)
                throw new IllegalArgumentException("fragment logical overlap/order");
            if (fragment.logicalOffset() + fragment.length() > logicalSize)
                throw new IllegalArgumentException("fragment outside logical table");
            KernelResource source = fragment.source();
            if (!(source instanceof Arm64Image)
                    && !(source instanceof BtfTable table && !table.isComposite()))
                throw new IllegalArgumentException(
                        "fragment source must be an image or ordinary BTF leaf");
            if (fragment.sourceOffset() > source.size()
                    || fragment.length() > source.size() - fragment.sourceOffset())
                throw new IllegalArgumentException("fragment outside source view");
            PreparedResources sourceOwner =
                    source instanceof Arm64Image image
                            ? image.owner()
                            : ((BtfTable) source).owner();
            long sourceBase =
                    source instanceof Arm64Image image
                            ? image.sourceOffset()
                            : ((BtfTable) source).sourceOffset();
            if (sourceBase < 0 || sourceBase > Long.MAX_VALUE - fragment.sourceOffset())
                throw new IllegalArgumentException("fragment physical range");
            long physicalOffset = sourceBase + fragment.sourceOffset();
            if (physicalOffset > Long.MAX_VALUE - fragment.length())
                throw new IllegalArgumentException("fragment physical range");
            for (FragmentOrigin prior : mapped) {
                if (prior.owner() == sourceOwner
                        && physicalOffset < prior.physicalOffset() + prior.length()
                        && prior.physicalOffset() < physicalOffset + fragment.length())
                    throw new IllegalArgumentException("fragment physical overlap within owner");
            }
            mapped.add(
                    new FragmentOrigin(
                            source,
                            sourceOwner,
                            fragment.sourceOffset(),
                            fragment.logicalOffset(),
                            fragment.length(),
                            physicalOffset));
            previousLogicalEnd = fragment.logicalOffset() + fragment.length();
        }
        ResourceOrigin firstOrigin = mapped.get(0).source().origin();
        ResourceOrigin facade =
                new ResourceOrigin(
                        firstOrigin.root(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(0),
                        UInt64.fromBits(logicalSize),
                        List.of(),
                        List.of());
        return new BtfTable(facade, logicalSize, target, endianness, mapped);
    }

    /** Returns whether this table is assembled from multiple fragments. */
    private boolean isComposite() {
        return compositeOrigin != null;
    }

    /** Returns whether this table is a composite view over fragments. */
    boolean composite() {
        return isComposite();
    }

    /** Returns the source fragments that form a composite table, in logical order. */
    List<FragmentOrigin> compositeFragments() {
        if (!isComposite()) throw new IllegalStateException("BTF table is not composite");
        return compositeOrigin.fragments();
    }

    /**
     * @return provenance for an ordinary bounded table view; on a composite table this is a
     *     synthetic summary rooted at the first fragment and is not physical provenance for the
     *     composite or its other fragments
     */
    public ResourceOrigin origin() {
        return origin;
    }

    /**
     * @return bytes available from this table view
     */
    public long size() {
        return size;
    }

    /**
     * Identifies the ABI used to interpret this table.
     *
     * @return the caller-declared target, which is not encoded by a raw BTF table
     */
    public BtfTarget target() {
        return target;
    }

    /**
     * Reports the byte order of the encoded records.
     *
     * @return byte order validated from the BTF magic
     */
    public Endianness endianness() {
        return endianness;
    }

    /**
     * Identifies the containing ELF section when one exists.
     *
     * @return the ELF section index, or empty for standalone BTF sources
     */
    public OptionalInt sectionIndex() {
        return sectionIndex < 0 ? OptionalInt.empty() : OptionalInt.of(sectionIndex);
    }

    /**
     * Reads an owned immutable block from this table.
     *
     * @param offset offset within this table
     * @param length requested byte count
     * @return the requested bytes
     * @throws IOException if the source read fails or violates its contract
     */
    public ByteBuffer readFully(long offset, int length) throws IOException {
        if (!isComposite()) return owner.readResource(sourceOffset, size, offset, length);
        try (PreparedResourcesAccess.CallBorrow borrow =
                PreparedResourcesAccess.borrow(List.of(this))) {
            try {
                return borrow.readFully(this, offset, length);
            } catch (PreparedResourcesAccess.ReadFault fault) {
                throw PreparedResourcesAccess.publicReadFailure(fault);
            }
        }
    }

    /** Returns the owner responsible for this table's reads and lifetime. */
    PreparedResources owner() {
        if (isComposite())
            throw new IllegalStateException("composite BTF table has no single owner");
        return owner;
    }

    /** Returns this table's offset within its root source. */
    long sourceOffset() {
        if (isComposite())
            throw new IllegalStateException("composite BTF table has no single source offset");
        return sourceOffset;
    }

    /**
     * A bounded leaf range placed at a caller-selected logical offset.
     *
     * @param source caller-prepared image or ordinary BTF leaf
     * @param sourceOffset offset within the source view
     * @param logicalOffset offset within the composed table
     * @param length number of bytes in this fragment
     */
    public record Fragment(
            KernelResource source, long sourceOffset, long logicalOffset, long length) {
        /** Describes a source fragment and its coordinates in a logical BTF table. */
        public Fragment {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Maps a source resource range to its logical offset and physical source offset in the
     * composite.
     */
    record FragmentOrigin(
            KernelResource source,
            PreparedResources owner,
            long sourceOffset,
            long logicalOffset,
            long length,
            long physicalOffset) {}

    /** Stores the logical size and fragments for a composite BTF table origin. */
    private record CompositeOrigin(long logicalSize, List<FragmentOrigin> fragments) {
        /** Validates and stores a positive composite size and its fragment list. */
        private CompositeOrigin {
            fragments = List.copyOf(fragments);
        }
    }
}
