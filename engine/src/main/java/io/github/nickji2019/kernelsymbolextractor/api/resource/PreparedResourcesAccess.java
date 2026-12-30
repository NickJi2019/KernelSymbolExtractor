/*
 * Provides internal creation and borrowing operations for prepared resource owners.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Same-version bridge for the preparation implementation; not part of the consumer API.
 *
 * @hidden
 */
@InternalEngineApi
public final class PreparedResourcesAccess {
    /** Prevents construction of this static resource-access utility. */
    private PreparedResourcesAccess() {}

    /**
     * Creates prepared resources with a reader and cleanup actions, inferring the root size.
     *
     * @param attempts outcomes recorded during preparation
     * @param reader byte-range reader for this resource owner
     * @param releases cleanup actions to run when the owner closes
     * @return owner retaining the reader and cleanup actions
     */
    @InternalEngineApi
    public static PreparedResources create(
            List<ResourceAttempt> attempts,
            BiFunction<Long, Integer, ByteBuffer> reader,
            List<? extends AutoCloseable> releases) {
        long rootSize =
                attempts.stream()
                        .filter(item -> item.sourceOffset().toBits() == 0L)
                        .mapToLong(item -> item.sourceLength().toBits())
                        .findFirst()
                        .orElse(0L);
        return create(attempts, rootSize, reader, releases);
    }

    /**
     * Creates prepared resources with an explicit root-source size.
     *
     * @param attempts outcomes recorded during preparation
     * @param rootSourceSize size of the root input in bytes
     * @param reader byte-range reader for this resource owner
     * @param releases cleanup actions to run when the owner closes
     * @return owner retaining the root extent, reader and cleanup actions
     */
    @InternalEngineApi
    public static PreparedResources create(
            List<ResourceAttempt> attempts,
            long rootSourceSize,
            BiFunction<Long, Integer, ByteBuffer> reader,
            List<? extends AutoCloseable> releases) {
        return create(attempts, rootSourceSize, reader, null, releases);
    }

    /** Uses one underlying reader for borrowed windows and direct destination fills.
     * @param attempts outcomes recorded during preparation
     * @param rootSourceSize size of the root input in bytes
     * @param reader byte-range reader for this resource owner
     * @param fill direct destination fill operation, or null to use reader windows
     * @param releases cleanup actions to run when the owner closes
     * @return owner retaining the root extent, readers and cleanup actions
     * @hidden
     */
    public static PreparedResources create(
            List<ResourceAttempt> attempts, long rootSourceSize,
            BiFunction<Long, Integer, ByteBuffer> reader,
            BiConsumer<Long, ByteBuffer> fill,
            List<? extends AutoCloseable> releases) {
        return new PreparedResources(
                attempts,
                new PreparedResources.Reader() {
                    public ByteBuffer read(long offset, int length) { return reader.apply(offset, length); }
                    public void readInto(long offset, ByteBuffer target) throws IOException {
                        if (fill == null) PreparedResources.Reader.super.readInto(offset, target);
                        else fill.accept(offset, target);
                    }
                },
                releases.stream()
                        .<PreparedResources.Releaser>map(
                                release ->
                                        () -> {
                                            try {
                                                release.close();
                                            } catch (IOException error) {
                                                throw error;
                                            } catch (Exception error) {
                                                throw new IOException(
                                                        "resource.cleanup_failed", error);
                                            }
                                        })
                        .collect(Collectors.toList()),
                rootSourceSize);
    }

    /**
     * Borrows the owners of the supplied resources for a bounded call lifetime.
     *
     * @param resources views needed for the duration of this call
     * @return borrow that must be closed when the call ends
     */
    @InternalEngineApi
    public static CallBorrow borrow(List<? extends KernelResource> resources) {
        return borrowInternal(resources, null);
    }

    /** Borrows resource owners and notifies the observer when each owner is released. */
    static CallBorrow borrowWithReleaseObserver(
            List<? extends KernelResource> resources, Consumer<PreparedResources> releaseObserver) {
        return borrowInternal(resources, ModelSupport.require(releaseObserver, "releaseObserver"));
    }

    /** Builds a borrow over resource owners and their leaf views, preserving release order. */
    private static CallBorrow borrowInternal(
            List<? extends KernelResource> resources, Consumer<PreparedResources> releaseObserver) {
        List<KernelResource> snapshot = List.copyOf(ModelSupport.require(resources, "resources"));
        if (snapshot.isEmpty()) throw new IllegalArgumentException("resources");
        Thread caller = Thread.currentThread();
        ArrayList<PreparedResources> owners = new ArrayList<>();
        IdentityHashMap<PreparedResources, Boolean> seenOwners = new IdentityHashMap<>();
        IdentityHashMap<KernelResource, CallBorrow.View> views = new IdentityHashMap<>();
        IdentityHashMap<PreparedResources, Long> minLogicalOffset = new IdentityHashMap<>();
        IdentityHashMap<PreparedResources, Integer> ownerEncounter = new IdentityHashMap<>();
        int encounter = 0;
        for (int index = 0; index < snapshot.size(); index++) {
            KernelResource resource = snapshot.get(index);
            if (resource instanceof BtfTable table && table.composite()) {
                views.put(table, new CallBorrow.View(null, 0, table.size(), null, table));
                for (BtfTable.FragmentOrigin fragment : table.compositeFragments()) {
                    addLeafView(
                            fragment.source(),
                            views,
                            seenOwners,
                            owners,
                            minLogicalOffset,
                            ownerEncounter,
                            fragment.logicalOffset(),
                            encounter++);
                }
            } else {
                long logical = index;
                addLeafView(
                        resource,
                        views,
                        seenOwners,
                        owners,
                        minLogicalOffset,
                        ownerEncounter,
                        logical,
                        encounter++);
            }
        }
        // Order each distinct owner by its earliest logical position, then by encounter order, so
        // release order remains deterministic for composite views.
        ArrayList<CallBorrow.OwnerOrder> order = new ArrayList<>(owners.size());
        for (PreparedResources owner : owners)
            order.add(
                    new CallBorrow.OwnerOrder(
                            owner, minLogicalOffset.get(owner), ownerEncounter.get(owner)));
        order.sort(
                java.util.Comparator.comparingLong(CallBorrow.OwnerOrder::logicalOffset)
                        .thenComparingInt(CallBorrow.OwnerOrder::encounter));
        ArrayList<PreparedResources> orderedOwners = new ArrayList<>(order.size());
        for (CallBorrow.OwnerOrder entry : order) orderedOwners.add(entry.owner());
        List<PreparedResources> admittedOwners = List.copyOf(orderedOwners);
        CallBorrow borrow = new CallBorrow(caller, admittedOwners, views, releaseObserver);
        int admitted = 0;
        try {
            for (PreparedResources owner : admittedOwners) {
                owner.admitCall();
                admitted++;
            }
            return borrow;
        } catch (Throwable failure) {
            for (int index = admitted - 1; index >= 0; index--)
                try {
                    PreparedResources owner = admittedOwners.get(index);
                    owner.releaseCall(caller);
                    borrow.notifyReleased(owner);
                } catch (Throwable cleanup) {
                    failure.addSuppressed(cleanup);
                }
            if (failure instanceof RuntimeException runtime) throw runtime;
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException("resource admission failed", failure);
        }
    }

    /** Adds a leaf resource view and its owner to the borrow's identity-indexed view map. */
    private static PreparedResources addLeafView(
            KernelResource resource,
            IdentityHashMap<KernelResource, CallBorrow.View> views,
            IdentityHashMap<PreparedResources, Boolean> seenOwners,
            ArrayList<PreparedResources> owners,
            IdentityHashMap<PreparedResources, Long> minLogicalOffset,
            IdentityHashMap<PreparedResources, Integer> ownerEncounter,
            long logicalOffset,
            int encounter) {
        PreparedResources owner;
        long sourceOffset;
        CallBorrow.ElfSupport elfSupport = null;
        if (resource instanceof EmbeddedKallsymsTable table) {
            owner = table.image().owner();
            sourceOffset = table.image().sourceOffset();
        } else if (resource instanceof Arm64Image image) {
            owner = image.owner();
            sourceOffset = image.sourceOffset();
        } else if (resource instanceof BtfTable table && !table.composite()) {
            owner = table.owner();
            sourceOffset = table.sourceOffset();
        } else if (resource instanceof IomemText text) {
            owner = text.owner();
            sourceOffset = 0;
        } else if (resource instanceof SymbolText text) {
            owner = text.owner();
            sourceOffset = text.sourceOffset();
        } else if (resource instanceof ElfSymbolTable table) {
            owner = table.owner();
            sourceOffset = table.sourceOffset();
            Object support = owner.elfCompanion(table);
            if (!(support instanceof CallBorrow.ElfSupport frozen))
                throw new IllegalArgumentException("missing ELF companion metadata");
            elfSupport = frozen;
        } else if (resource instanceof ElfDataRegion data) {
            owner = data.owner();
            sourceOffset = data.sourceOffset();
        } else if (resource instanceof FdtBlob blob) {
            owner = blob.owner();
            sourceOffset = blob.sourceOffset();
        } else throw new IllegalArgumentException("unsupported borrowed resource");
        if (owner.resources().stream().noneMatch(candidate -> candidate == resource))
            throw new IllegalArgumentException("foreign resource");
        long rootSize = owner.rootSourceSize();
        long resourceSize = resource.size();
        if (sourceOffset < 0 || resourceSize < 0 || sourceOffset > Long.MAX_VALUE - resourceSize)
            throw new IllegalArgumentException("resource range is invalid");
        if (resource instanceof FdtBlob
                && (sourceOffset > rootSize || resourceSize > rootSize - sourceOffset))
            throw new IllegalArgumentException("resource range is outside its owner");
        views.put(
                resource, new CallBorrow.View(owner, sourceOffset, resourceSize, elfSupport, null));
        if (seenOwners.put(owner, Boolean.TRUE) == null) {
            owners.add(owner);
            ownerEncounter.put(owner, encounter);
            minLogicalOffset.put(owner, logicalOffset);
        } else minLogicalOffset.put(owner, Math.min(minLogicalOffset.get(owner), logicalOffset));
        return owner;
    }

    /** Converts an internal resource read fault to the public IOException form. */
    static IOException publicReadFailure(ReadFault fault) {
        String code =
                switch (fault.kind()) {
                    case READ -> "resource.read_failed";
                    case DENIED -> "input.denied";
                    case SOURCE_CONTRACT -> "input.source_contract";
                    case RESOURCE -> "resource.scratch_failed";
                    case CANCELLED -> "resource.read_failed";
                };
        if (fault.kind() == ReadFaultKind.CANCELLED) Thread.currentThread().interrupt();
        return new IOException(code, fault.getCause());
    }

    /**
     * Returns the root-source offset represented by a device-tree blob.
     *
     * @param blob prepared device tree
     * @return byte position of the blob in the root input
     */
    @InternalEngineApi
    public static long fdtBlobRootOffset(FdtBlob blob) {
        return ModelSupport.require(blob, "blob").sourceOffset();
    }

    /**
     * Returns the embedded kallsyms tables associated with an ARM64 image.
     *
     * @param image image containing the tables
     * @return tables registered with this image
     */
    @InternalEngineApi
    public static List<EmbeddedKallsymsTable> embeddedKallsymsTables(Arm64Image image) {
        return List.copyOf(
                image.owner().resources().stream()
                        .filter(
                                resource ->
                                        resource instanceof EmbeddedKallsymsTable table
                                                && table.image() == image)
                        .map(resource -> (EmbeddedKallsymsTable) resource)
                        .collect(java.util.stream.Collectors.toList()));
    }

    /**
     * Returns the cached embedded kallsyms index for an image.
     *
     * @param image image whose cached index is requested
     * @return cached index associated with the image
     */
    @InternalEngineApi
    public static Object embeddedKallsymsIndex(Arm64Image image) {
        return image.owner().embeddedKallsymsIndex(image);
    }

    /**
     * Stores the cached embedded kallsyms index for an image.
     *
     * @param image image receiving the index
     * @param index index retained for later calls
     */
    @InternalEngineApi
    public static void setEmbeddedKallsymsIndex(Arm64Image image, Object index) {
        image.owner().setEmbeddedKallsymsIndex(image, index);
    }

    /**
     * Returns parser metadata retained by an embedded kallsyms table.
     *
     * @param table prepared symbol table
     * @return metadata attached during preparation
     */
    @InternalEngineApi
    public static Object embeddedKallsymsMetadata(EmbeddedKallsymsTable table) {
        return table.image().owner().embeddedKallsymsMetadata(table);
    }

    /**
     * Adds an embedded kallsyms table through the internal resource access boundary.
     *
     * @param owner owner of the prepared view
     * @param image image that contains the table
     * @param count symbol count
     * @param encoding table encoding
     * @param regions source byte ranges covered by this table
     * @param metadata parser metadata retained with the view
     * @return newly registered table
     */
    @InternalEngineApi
    public static EmbeddedKallsymsTable addEmbeddedKallsymsTable(
            PreparedResources owner,
            Arm64Image image,
            long count,
            EmbeddedKallsymsTable.Encoding encoding,
            List<EvidenceLocation.ArtifactByteRange> regions,
            Object metadata) {
        return owner.addEmbeddedKallsymsTable(image, count, encoding, regions, metadata);
    }

    /**
     * Adds an ARM64 image through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param declaredImageSize image size declared in its header
     * @param endianness byte order of the underlying data
     * @param sourceOffset starting byte offset for the view
     * @return registered image
     */
    @InternalEngineApi
    public static Arm64Image addArm64Image(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            UInt64 declaredImageSize,
            Endianness endianness,
            long sourceOffset) {
        return owner.addArm64Image(origin, size, declaredImageSize, endianness, sourceOffset);
    }

    /**
     * Adds a BTF table through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param target caller-supplied BTF target
     * @param endianness byte order of the underlying data
     * @param sourceOffset starting byte offset for the view
     * @return registered BTF table
     */
    @InternalEngineApi
    public static BtfTable addBtfTable(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            long sourceOffset) {
        return owner.addBtfTable(origin, size, target, endianness, sourceOffset);
    }

    /**
     * Adds a BTF table extracted from an ELF section through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param target caller-supplied BTF target
     * @param endianness byte order of the underlying data
     * @param sourceOffset starting byte offset for the view
     * @param sectionIndex zero-based ELF section index
     * @return registered BTF section
     */
    @InternalEngineApi
    public static BtfTable addElfBtfTable(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            long sourceOffset,
            int sectionIndex) {
        return owner.addBtfTable(origin, size, target, endianness, sourceOffset, sectionIndex);
    }

    /**
     * Adds an iomem text resource through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @return registered memory map text
     */
    @InternalEngineApi
    public static IomemText addIomemText(
            PreparedResources owner, ResourceOrigin origin, long size) {
        return owner.addIomemText(origin, size);
    }

    /**
     * Adds symbol text through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param addressSpace coordinate system used for symbol addresses
     * @param sourceOffset starting byte offset for the view
     * @return registered symbol text
     */
    @InternalEngineApi
    public static SymbolText addSymbolText(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            AddressSpace addressSpace,
            long sourceOffset) {
        return owner.addSymbolText(origin, size, addressSpace, sourceOffset);
    }

    /**
     * Adds a device-tree blob through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param sourceOffset starting byte offset for the view
     * @param childIndex ordinal of this blob in its container, when applicable
     * @param entry DTBO entry metadata, when available
     * @return registered device tree
     */
    @InternalEngineApi
    public static FdtBlob addFdtBlob(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            long sourceOffset,
            Integer childIndex,
            FdtBlob.DtboEntry entry) {
        return owner.addFdtBlob(origin, size, sourceOffset, childIndex, entry);
    }

    /**
     * Adds an ELF symbol table with its parser support metadata through the access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param sectionIndex zero-based ELF section index
     * @param sectionName section name from the ELF section table
     * @param machine architecture identifier from the ELF header
     * @param endianness byte order of the underlying data
     * @param sourceOffset starting byte offset for the view
     * @param support metadata for accessing companion sections
     * @return registered ELF symbol table
     */
    @InternalEngineApi
    public static ElfSymbolTable addElfSymbolTable(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int machine,
            Endianness endianness,
            long sourceOffset,
            Object support) {
        return owner.addElfSymbolTable(
                origin,
                size,
                sectionIndex,
                sectionName,
                machine,
                endianness,
                sourceOffset,
                CallBorrow.freezeElfSupport(support, owner.rootSourceSize()));
    }

    /**
     * Returns frozen ELF section support metadata associated with the table.
     *
     * @param owner owner that retains the registered view
     * @param resource ELF symbol table whose support is requested
     * @return companion metadata associated with this symbol table
     */
    @InternalEngineApi
    public static Object elfSymbolTableSupport(PreparedResources owner, ElfSymbolTable resource) {
        Object support = owner.elfCompanion(resource);
        if (!(support instanceof CallBorrow.ElfSupport frozen))
            throw new IllegalArgumentException("missing ELF companion metadata");
        return frozen.parserMetadata();
    }

    /**
     * Adds an ELF data region through the internal resource access boundary.
     *
     * @param owner owner that retains the registered view
     * @param origin source coordinates and conversion history
     * @param size size of the view in bytes
     * @param sectionIndex zero-based ELF section index
     * @param sectionName section name from the ELF section table
     * @param machine architecture identifier from the ELF header
     * @param endianness byte order of the underlying data
     * @param address address assigned to this data region
     * @param sourceOffset starting byte offset for the view
     * @return registered ELF data region
     */
    @InternalEngineApi
    public static ElfDataRegion addElfDataRegion(
            PreparedResources owner,
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int machine,
            Endianness endianness,
            UInt64 address,
            long sourceOffset) {
        return owner.addElfDataRegion(
                origin,
                size,
                sectionIndex,
                sectionName,
                machine,
                endianness,
                address,
                sourceOffset);
    }

    /** Identifies why an internal prepared-resource read failed. */
    @InternalEngineApi
    public enum ReadFaultKind {
        /** A prepared-resource read failed while reading the requested bytes. */
        READ,
        /** The source denied access to the requested bytes. */
        DENIED,
        /** The source violated its read contract while servicing the request. */
        SOURCE_CONTRACT,
        /** A resource-level failure prevented the requested read. */
        RESOURCE,
        /** Cancellation stopped the requested prepared-resource read. */
        CANCELLED
    }

    /**
     * Typed bridge fault; its category is consumed internally and the public boundary remains
     * IOException.
     */
    @InternalEngineApi
    public static final class ReadFault extends IOException {
        /** Classification used when translating a failed resource read. */
        private final ReadFaultKind kind;

        /**
         * Creates a typed read fault with its underlying cause.
         *
         * @param kind category of the read failure
         * @param cause underlying read error
         */
        public ReadFault(ReadFaultKind kind, Throwable cause) {
            super("prepared resource read failed", cause);
            this.kind = ModelSupport.require(kind, "kind");
        }

        /**
         * Returns the category of this read fault.
         *
         * @return category assigned to this read error
         */
        @InternalEngineApi
        public ReadFaultKind kind() {
            return kind;
        }
    }

    /** One synchronous call admission across the distinct owners of its selected views. */
    @InternalEngineApi
    public static final class CallBorrow implements AutoCloseable {
        private final Thread caller;
        private final List<PreparedResources> owners;
        private final IdentityHashMap<KernelResource, View> views;
        private final Consumer<PreparedResources> releaseObserver;
        private boolean closed;

        /**
         * Creates a borrow for the calling thread and indexes the borrowed owners and resource
         * views.
         */
        private CallBorrow(
                Thread caller,
                List<PreparedResources> owners,
                IdentityHashMap<KernelResource, View> views,
                Consumer<PreparedResources> releaseObserver) {
            this.caller = caller;
            this.owners = owners;
            this.views = views;
            this.releaseObserver = releaseObserver;
        }

        /**
         * Freezes parser-provided ELF support metadata into validated root-relative section ranges.
         */
        private static ElfSupport freezeElfSupport(Object value, long rootSourceSize) {
            if (!(value instanceof Object[] parts) || parts.length != 3 || parts[0] == null)
                throw new IllegalArgumentException("missing ELF companion metadata");
            return new ElfSupport(
                    parts[0],
                    sectionRange(parts[1], false, rootSourceSize),
                    sectionRange(parts[2], true, rootSourceSize));
        }

        /** Extracts and validates an optional ELF section range against the root source size. */
        private static SectionRange sectionRange(
                Object value, boolean optional, long rootSourceSize) {
            if (value == null && optional) return null;
            if (!(value instanceof long[] fields)
                    || fields.length != 4
                    || fields[0] < 0
                    || fields[0] > Integer.MAX_VALUE
                    || fields[3] != 0 && fields[3] != 1)
                throw new IllegalArgumentException("invalid ELF companion range metadata");
            long offset = fields[1];
            long size = fields[2];
            boolean inRoot =
                    offset >= 0
                            && size >= 0
                            && offset <= rootSourceSize
                            && size <= rootSourceSize - offset;
            return new SectionRange((int) fields[0], offset, size, fields[3] == 1 && inRoot);
        }

        /**
         * Reads the complete requested range from a resource held by this borrow.
         *
         * @param resource borrowed resource to read
         * @param offset starting byte offset in the resource
         * @param length number of bytes to read
         * @return the requested bytes
         * @throws IOException if the underlying read fails
         */
        @InternalEngineApi
        public ByteBuffer readFully(KernelResource resource, long offset, int length)
                throws IOException {
            if (Thread.currentThread() != caller)
                throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null) throw new IllegalArgumentException("resource is not borrowed");
            if (view.composite() != null) return readComposite(view.composite(), offset, length);
            return view.owner()
                    .readAdmitted(view.sourceOffset(), view.size(), offset, length, caller);
        }

        /**
         * Fills exclusive result or work storage without creating intermediate leaf blocks.
         * @param resource resource admitted by this borrow
         * @param offset byte offset within the resource
         * @param target destination whose remaining window is filled
         * @throws IOException if reading the source fails
         * @hidden
         */
        public void readInto(KernelResource resource, long offset, ByteBuffer target) throws IOException {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null) throw new IllegalArgumentException("resource is not borrowed");
            if (view.composite() != null) readCompositeInto(view.composite(), offset, target);
            else view.owner().readIntoAdmitted(view.sourceOffset(), view.size(), offset, target, caller);
        }

        /** Reads a range spanning a composite BTF table's logical fragments. */
        private ByteBuffer readComposite(BtfTable table, long offset, int length) throws IOException {
            if (length < 1 || length > KernelResource.MAX_READ_BYTES) throw new IllegalArgumentException("read range");
            ByteBuffer output = ByteBuffer.allocate(length);
            readCompositeInto(table, offset, output);
            return output.flip().asReadOnlyBuffer();
        }

        private void readCompositeInto(BtfTable table, long offset, ByteBuffer output)
                throws IOException {
            int length = output.remaining();
            if (length < 1
                    || length > KernelResource.MAX_READ_BYTES
                    || offset < 0
                    || offset > table.size()
                    || (long) length > table.size() - offset)
                throw new IllegalArgumentException("read range");
            // Validate the whole logical range first; this prevents returning a partial read when
            // the request crosses a gap between BTF fragments.
            long end = offset + length;
            long cursor = offset;
            for (BtfTable.FragmentOrigin fragment : table.compositeFragments()) {
                long fragmentEnd = fragment.logicalOffset() + fragment.length();
                if (fragmentEnd <= cursor) continue;
                if (fragment.logicalOffset() > cursor)
                    throw new IllegalArgumentException("read crosses BTF gap");
                cursor = Math.min(end, fragmentEnd);
                if (cursor == end) break;
            }
            if (cursor != end) throw new IllegalArgumentException("read crosses BTF gap");
            cursor = offset;
            for (BtfTable.FragmentOrigin fragment : table.compositeFragments()) {
                long fragmentEnd = fragment.logicalOffset() + fragment.length();
                if (fragmentEnd <= cursor) continue;
                if (fragment.logicalOffset() > cursor)
                    throw new IllegalArgumentException("read crosses BTF gap");
                int partLength = (int) Math.min(end - cursor, fragmentEnd - cursor);
                long sourceOffset = fragment.sourceOffset() + cursor - fragment.logicalOffset();
                View leaf = views.get(fragment.source());
                if (leaf == null || leaf.composite() != null)
                    throw new IllegalArgumentException("BTF fragment is not borrowed");
                ByteBuffer part = output.slice();
                part.limit(partLength);
                leaf.owner().readIntoAdmitted(
                        leaf.sourceOffset() + sourceOffset, leaf.size() - sourceOffset,
                        0, part, caller);
                output.position(output.position() + partLength);
                cursor += partLength;
                if (cursor == end) break;
            }
            if (cursor != end) throw new IllegalArgumentException("read crosses BTF gap");
        }

        /**
         * Returns the root-source size associated with a borrowed resource.
         *
         * @param resource view whose root extent is requested
         * @return root input size in bytes
         */
        @InternalEngineApi
        public long rootSourceSize(KernelResource resource) {
            if (Thread.currentThread() != caller)
                throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null || view.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return view.owner().rootSourceSize();
        }

        /**
         * Checks whether two resources share the same prepared-resource owner.
         *
         * @param left first borrowed view
         * @param right second borrowed view
         * @return whether the views share an owner
         */
        @InternalEngineApi
        public boolean sharesOwner(KernelResource left, KernelResource right) {
            if (Thread.currentThread() != caller)
                throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View leftView = views.get(left);
            View rightView = views.get(right);
            if (leftView == null
                    || rightView == null
                    || leftView.composite() != null
                    || rightView.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return leftView.owner() == rightView.owner();
        }

        /**
         * Returns the frozen parser support metadata for an ELF symbol table.
         *
         * @param resource symbol table whose companion metadata is requested
         * @return registered companion metadata
         */
        @InternalEngineApi
        public Object elfSymbolTableSupport(ElfSymbolTable resource) {
            View view = view(resource);
            if (view.elfSupport() == null)
                throw new IllegalArgumentException("not an ELF symbol table");
            return view.elfSupport().parserMetadata();
        }

        /**
         * Reads a bounded range from an ELF companion section.
         *
         * @param resource symbol table associated with the companion section
         * @param sectionIndex index of the ELF companion section
         * @param offset starting byte offset in the companion section
         * @param length number of bytes to read
         * @return the requested section bytes
         * @throws IOException if the underlying section read fails
         */
        @InternalEngineApi
        public ByteBuffer readElfCompanion(
                ElfSymbolTable resource, int sectionIndex, long offset, int length)
                throws IOException {
            View view = view(resource);
            ElfSupport support = view.elfSupport();
            if (support == null) throw new IllegalArgumentException("not an ELF symbol table");
            SectionRange selected = null;
            if (support.stringTable() != null
                    && support.stringTable().sectionIndex() == sectionIndex)
                selected = support.stringTable();
            else if (support.sectionNameTable() != null
                    && support.sectionNameTable().sectionIndex() == sectionIndex)
                selected = support.sectionNameTable();
            if (selected == null
                    || !selected.validRange()
                    || offset < 0
                    || length < 1
                    || offset > selected.size()
                    || (long) length > selected.size() - offset)
                throw new IllegalArgumentException("ELF companion range");
            return view.owner()
                    .readAdmitted(selected.offset(), selected.size(), offset, length, caller);
        }

        /**
         * Fills a validated ELF companion window.
         * @param resource borrowed ELF symbol table
         * @param sectionIndex validated companion section index
         * @param offset byte offset within that companion section
         * @param target destination whose remaining window is filled
         * @throws IOException if reading the source fails
         * @hidden
         */
        public void readElfCompanionInto(
                ElfSymbolTable resource, int sectionIndex, long offset, ByteBuffer target)
                throws IOException {
            int length = target.remaining();
            View view = view(resource);
            ElfSupport support = view.elfSupport();
            if (support == null) throw new IllegalArgumentException("not an ELF symbol table");
            SectionRange selected = null;
            if (support.stringTable() != null
                    && support.stringTable().sectionIndex() == sectionIndex)
                selected = support.stringTable();
            else if (support.sectionNameTable() != null
                    && support.sectionNameTable().sectionIndex() == sectionIndex)
                selected = support.sectionNameTable();
            if (selected == null
                    || !selected.validRange()
                    || offset < 0
                    || length < 1
                    || offset > selected.size()
                    || (long) length > selected.size() - offset)
                throw new IllegalArgumentException("ELF companion range");
            view.owner()
                    .readIntoAdmitted(selected.offset(), selected.size(), offset, target, caller);
        }

        /**
         * Returns the borrow view associated with a resource, rejecting resources not included in
         * the borrow.
         */
        private View view(KernelResource resource) {
            if (Thread.currentThread() != caller)
                throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null || view.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return view;
        }

        /** Releases borrowed owner calls and notifies the release observer. */
        @Override
        public void close() {
            if (Thread.currentThread() != caller)
                throw new IllegalStateException("borrow thread changed");
            if (closed) return;
            closed = true;
            Throwable first = null;
            for (int index = owners.size() - 1; index >= 0; index--)
                try {
                    PreparedResources owner = owners.get(index);
                    owner.releaseCall(caller);
                    notifyReleased(owner);
                } catch (Throwable failure) {
                    if (first == null) first = failure;
                    else first.addSuppressed(failure);
                }
            if (first instanceof RuntimeException runtime) throw runtime;
            if (first instanceof Error error) throw error;
            if (first != null) throw new IllegalStateException("resource release failed", first);
        }

        /** Notifies the observer after a prepared resource owner has been released. */
        private void notifyReleased(PreparedResources owner) {
            if (releaseObserver == null) return;
            try {
                releaseObserver.accept(owner);
            } catch (Throwable ignored) {
                /* diagnostics must not alter lease cleanup */
            }
        }

        /** Stores validated section identity and range metadata for an ELF support section. */
        private record SectionRange(int sectionIndex, long offset, long size, boolean validRange) {}

        /** Stores parser metadata and the ELF string and section-name table ranges. */
        private record ElfSupport(
                Object parserMetadata, SectionRange stringTable, SectionRange sectionNameTable) {}

        /**
         * Maps a resource to its owner, root-source range and optional ELF or composite metadata.
         */
        private record View(
                PreparedResources owner,
                long sourceOffset,
                long size,
                ElfSupport elfSupport,
                BtfTable composite) {}

        /** Orders resource owners by logical offset and stable encounter order during release. */
        private record OwnerOrder(PreparedResources owner, long logicalOffset, int encounter) {}
    }
}
