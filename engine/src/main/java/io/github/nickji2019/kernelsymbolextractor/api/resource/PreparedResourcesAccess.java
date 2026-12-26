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
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Same-version bridge for the preparation implementation; not part of the consumer API.
 *
 * @hidden
 */
@InternalEngineApi
public final class PreparedResourcesAccess {
    private PreparedResourcesAccess() {
    }

    @InternalEngineApi
    public static PreparedResources create(List<ResourceAttempt> attempts,
                                           BiFunction<Long, Integer, ByteChunk> reader, List<? extends AutoCloseable> releases) {
        long rootSize = attempts.stream().filter(item -> item.sourceOffset().toBits() == 0L)
                .mapToLong(item -> item.sourceLength().toBits()).findFirst().orElse(0L);
        return create(attempts, rootSize, reader, releases);
    }

    @InternalEngineApi
    public static PreparedResources create(List<ResourceAttempt> attempts, long rootSourceSize,
                                           BiFunction<Long, Integer, ByteChunk> reader, List<? extends AutoCloseable> releases) {
        return new PreparedResources(attempts, reader::apply, releases.stream().<PreparedResources.Releaser>map(
                release -> () -> {
                    try {
                        release.close();
                    } catch (IOException error) {
                        throw error;
                    } catch (Exception error) {
                        throw new IOException("resource.cleanup_failed", error);
                    }
                }).collect(Collectors.toList()), rootSourceSize);
    }

    @InternalEngineApi
    public static CallBorrow borrow(List<? extends KernelResource> resources) {
        return borrowInternal(resources, null);
    }

    static CallBorrow borrowWithReleaseObserver(List<? extends KernelResource> resources,
                                                Consumer<PreparedResources> releaseObserver) {
        return borrowInternal(resources, ModelSupport.require(releaseObserver, "releaseObserver"));
    }

    private static CallBorrow borrowInternal(List<? extends KernelResource> resources,
                                             Consumer<PreparedResources> releaseObserver) {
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
                    addLeafView(fragment.source(), views, seenOwners, owners, minLogicalOffset,
                            ownerEncounter, fragment.logicalOffset(), encounter++);
                }
            } else {
                long logical = index;
                addLeafView(resource, views, seenOwners, owners,
                        minLogicalOffset, ownerEncounter, logical, encounter++);
            }
        }
        ArrayList<CallBorrow.OwnerOrder> order = new ArrayList<>(owners.size());
        for (PreparedResources owner : owners)
            order.add(new CallBorrow.OwnerOrder(owner,
                    minLogicalOffset.get(owner), ownerEncounter.get(owner)));
        order.sort(java.util.Comparator.comparingLong(CallBorrow.OwnerOrder::logicalOffset)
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

    private static PreparedResources addLeafView(KernelResource resource,
                                                 IdentityHashMap<KernelResource, CallBorrow.View> views,
                                                 IdentityHashMap<PreparedResources, Boolean> seenOwners,
                                                 ArrayList<PreparedResources> owners,
                                                 IdentityHashMap<PreparedResources, Long> minLogicalOffset,
                                                 IdentityHashMap<PreparedResources, Integer> ownerEncounter,
                                                 long logicalOffset, int encounter) {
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
        if (resource instanceof FdtBlob && (sourceOffset > rootSize || resourceSize > rootSize - sourceOffset))
            throw new IllegalArgumentException("resource range is outside its owner");
        views.put(resource, new CallBorrow.View(owner, sourceOffset, resourceSize, elfSupport, null));
        if (seenOwners.put(owner, Boolean.TRUE) == null) {
            owners.add(owner);
            ownerEncounter.put(owner, encounter);
            minLogicalOffset.put(owner, logicalOffset);
        } else minLogicalOffset.put(owner, Math.min(minLogicalOffset.get(owner), logicalOffset));
        return owner;
    }

    static IOException publicReadFailure(ReadFault fault) {
        String code = switch (fault.kind()) {
            case READ -> "resource.read_failed";
            case DENIED -> "input.denied";
            case SOURCE_CONTRACT -> "input.source_contract";
            case RESOURCE -> "resource.scratch_failed";
            case CANCELLED -> "resource.read_failed";
        };
        if (fault.kind() == ReadFaultKind.CANCELLED) Thread.currentThread().interrupt();
        return new IOException(code, fault.getCause());
    }

    @InternalEngineApi
    public static long fdtBlobRootOffset(FdtBlob blob) {
        return ModelSupport.require(blob, "blob").sourceOffset();
    }

    @InternalEngineApi
    public static List<EmbeddedKallsymsTable> embeddedKallsymsTables(Arm64Image image) {
        return List.copyOf(image.owner().resources().stream().filter(resource -> resource instanceof EmbeddedKallsymsTable table
                        && table.image() == image).map(resource -> (EmbeddedKallsymsTable) resource)
                .collect(java.util.stream.Collectors.toList()));
    }

    @InternalEngineApi
    public static Object embeddedKallsymsIndex(Arm64Image image) {
        return image.embeddedKallsymsIndex();
    }

    @InternalEngineApi
    public static void setEmbeddedKallsymsIndex(Arm64Image image, Object index) {
        image.embeddedKallsymsIndex(index);
    }

    @InternalEngineApi
    public static Object embeddedKallsymsMetadata(EmbeddedKallsymsTable table) {
        return table.parserMetadata();
    }

    @InternalEngineApi
    public static EmbeddedKallsymsTable addEmbeddedKallsymsTable(PreparedResources owner, Arm64Image image,
                                                                 long count, EmbeddedKallsymsTable.Encoding encoding, List<EvidenceLocation.ArtifactByteRange> regions, Object metadata) {
        return owner.addEmbeddedKallsymsTable(image, count, encoding, regions, metadata);
    }

    @InternalEngineApi
    public static Arm64Image addArm64Image(PreparedResources owner, ResourceOrigin origin,
                                           long size, UInt64 declaredImageSize, Endianness endianness, long sourceOffset) {
        return owner.addArm64Image(origin, size, declaredImageSize, endianness, sourceOffset);
    }

    @InternalEngineApi
    public static BtfTable addBtfTable(PreparedResources owner, ResourceOrigin origin,
                                       long size, BtfTarget target, Endianness endianness, long sourceOffset) {
        return owner.addBtfTable(origin, size, target, endianness, sourceOffset);
    }

    @InternalEngineApi
    public static BtfTable addElfBtfTable(PreparedResources owner, ResourceOrigin origin,
                                          long size, BtfTarget target, Endianness endianness, long sourceOffset, int sectionIndex) {
        return owner.addBtfTable(origin, size, target, endianness, sourceOffset, sectionIndex);
    }

    @InternalEngineApi
    public static IomemText addIomemText(PreparedResources owner, ResourceOrigin origin, long size) {
        return owner.addIomemText(origin, size);
    }

    @InternalEngineApi
    public static SymbolText addSymbolText(PreparedResources owner, ResourceOrigin origin,
                                           long size, AddressSpace addressSpace, long sourceOffset) {
        return owner.addSymbolText(origin, size, addressSpace, sourceOffset);
    }

    @InternalEngineApi
    public static FdtBlob addFdtBlob(PreparedResources owner, ResourceOrigin origin, long size,
                                     long sourceOffset, Integer childIndex, FdtBlob.DtboEntry entry) {
        return owner.addFdtBlob(origin, size, sourceOffset, childIndex, entry);
    }

    @InternalEngineApi
    public static ElfSymbolTable addElfSymbolTable(PreparedResources owner, ResourceOrigin origin,
                                                   long size, int sectionIndex, String sectionName, int machine, Endianness endianness,
                                                   long sourceOffset, Object support) {
        return owner.addElfSymbolTable(origin, size, sectionIndex, sectionName, machine,
                endianness, sourceOffset,
                CallBorrow.freezeElfSupport(support, owner.rootSourceSize()));
    }

    @InternalEngineApi
    public static Object elfSymbolTableSupport(PreparedResources owner, ElfSymbolTable resource) {
        Object support = owner.elfCompanion(resource);
        if (!(support instanceof CallBorrow.ElfSupport frozen))
            throw new IllegalArgumentException("missing ELF companion metadata");
        return frozen.parserMetadata();
    }

    @InternalEngineApi
    public static ElfDataRegion addElfDataRegion(PreparedResources owner, ResourceOrigin origin,
                                                 long size, int sectionIndex, String sectionName, int machine, Endianness endianness,
                                                 UInt64 address, long sourceOffset) {
        return owner.addElfDataRegion(origin, size, sectionIndex, sectionName, machine,
                endianness, address, sourceOffset);
    }

    @InternalEngineApi
    public enum ReadFaultKind {READ, DENIED, SOURCE_CONTRACT, RESOURCE, CANCELLED}

    /**
     * Typed bridge fault; its category is consumed internally and the public boundary remains IOException.
     */
    @InternalEngineApi
    public static final class ReadFault extends IOException {
        private final ReadFaultKind kind;

        public ReadFault(ReadFaultKind kind, Throwable cause) {
            super("prepared resource read failed", cause);
            this.kind = ModelSupport.require(kind, "kind");
        }

        @InternalEngineApi
        public ReadFaultKind kind() {
            return kind;
        }
    }

    /**
     * One synchronous call admission across the distinct owners of its selected views.
     */
    @InternalEngineApi
    public static final class CallBorrow implements AutoCloseable {
        private final Thread caller;
        private final List<PreparedResources> owners;
        private final IdentityHashMap<KernelResource, View> views;
        private final Consumer<PreparedResources> releaseObserver;
        private boolean closed;
        private CallBorrow(Thread caller, List<PreparedResources> owners,
                           IdentityHashMap<KernelResource, View> views,
                           Consumer<PreparedResources> releaseObserver) {
            this.caller = caller;
            this.owners = owners;
            this.views = views;
            this.releaseObserver = releaseObserver;
        }

        private static ElfSupport freezeElfSupport(Object value, long rootSourceSize) {
            if (!(value instanceof Object[] parts) || parts.length != 3 || parts[0] == null)
                throw new IllegalArgumentException("missing ELF companion metadata");
            return new ElfSupport(parts[0], sectionRange(parts[1], false, rootSourceSize),
                    sectionRange(parts[2], true, rootSourceSize));
        }

        private static SectionRange sectionRange(Object value, boolean optional, long rootSourceSize) {
            if (value == null && optional) return null;
            if (!(value instanceof long[] fields) || fields.length != 4 ||
                    fields[0] < 0 || fields[0] > Integer.MAX_VALUE ||
                    fields[3] != 0 && fields[3] != 1)
                throw new IllegalArgumentException("invalid ELF companion range metadata");
            long offset = fields[1];
            long size = fields[2];
            boolean inRoot = offset >= 0 && size >= 0 && offset <= rootSourceSize &&
                    size <= rootSourceSize - offset;
            return new SectionRange((int) fields[0], offset, size, fields[3] == 1 && inRoot);
        }

        @InternalEngineApi
        public ByteChunk readFully(KernelResource resource, long offset, int length) throws IOException {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null) throw new IllegalArgumentException("resource is not borrowed");
            if (view.composite() != null) return readComposite(view.composite(), offset, length);
            return view.owner().readAdmitted(view.sourceOffset(), view.size(), offset, length, caller);
        }

        private ByteChunk readComposite(BtfTable table, long offset, int length) throws IOException {
            if (length < 1 || length > ByteChunk.MAX_BYTES || offset < 0 || offset > table.size() ||
                    (long) length > table.size() - offset)
                throw new IllegalArgumentException("read range");
            long end = offset + length;
            long cursor = offset;
            for (BtfTable.FragmentOrigin fragment : table.compositeFragments()) {
                long fragmentEnd = fragment.logicalOffset() + fragment.length();
                if (fragmentEnd <= cursor) continue;
                if (fragment.logicalOffset() > cursor) throw new IllegalArgumentException("read crosses BTF gap");
                cursor = Math.min(end, fragmentEnd);
                if (cursor == end) break;
            }
            if (cursor != end) throw new IllegalArgumentException("read crosses BTF gap");
            ByteBuffer output = ByteBuffer.allocate(length);
            cursor = offset;
            for (BtfTable.FragmentOrigin fragment : table.compositeFragments()) {
                long fragmentEnd = fragment.logicalOffset() + fragment.length();
                if (fragmentEnd <= cursor) continue;
                if (fragment.logicalOffset() > cursor) throw new IllegalArgumentException("read crosses BTF gap");
                int partLength = (int) Math.min(end - cursor, fragmentEnd - cursor);
                long sourceOffset = fragment.sourceOffset() + cursor - fragment.logicalOffset();
                View leaf = views.get(fragment.source());
                if (leaf == null || leaf.composite() != null)
                    throw new IllegalArgumentException("BTF fragment is not borrowed");
                output.put(leaf.owner().readAdmitted(leaf.sourceOffset() + sourceOffset,
                        leaf.size() - sourceOffset, 0, partLength, caller).asReadOnlyBuffer());
                cursor += partLength;
                if (cursor == end) break;
            }
            if (cursor != end) throw new IllegalArgumentException("read crosses BTF gap");
            output.flip();
            return ByteChunk.copyOf(output.asReadOnlyBuffer());
        }

        @InternalEngineApi
        public long rootSourceSize(KernelResource resource) {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null || view.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return view.owner().rootSourceSize();
        }

        @InternalEngineApi
        public boolean sharesOwner(KernelResource left, KernelResource right) {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View leftView = views.get(left);
            View rightView = views.get(right);
            if (leftView == null || rightView == null || leftView.composite() != null || rightView.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return leftView.owner() == rightView.owner();
        }

        @InternalEngineApi
        public Object elfSymbolTableSupport(ElfSymbolTable resource) {
            View view = view(resource);
            if (view.elfSupport() == null) throw new IllegalArgumentException("not an ELF symbol table");
            return view.elfSupport().parserMetadata();
        }

        @InternalEngineApi
        public ByteChunk readElfCompanion(ElfSymbolTable resource, int sectionIndex,
                                          long offset, int length) throws IOException {
            View view = view(resource);
            ElfSupport support = view.elfSupport();
            if (support == null) throw new IllegalArgumentException("not an ELF symbol table");
            SectionRange selected = null;
            if (support.stringTable() != null && support.stringTable().sectionIndex() == sectionIndex)
                selected = support.stringTable();
            else if (support.sectionNameTable() != null &&
                    support.sectionNameTable().sectionIndex() == sectionIndex)
                selected = support.sectionNameTable();
            if (selected == null || !selected.validRange() || offset < 0 || length < 1 || offset > selected.size()
                    || (long) length > selected.size() - offset)
                throw new IllegalArgumentException("ELF companion range");
            return view.owner().readAdmitted(selected.offset(), selected.size(), offset, length, caller);
        }

        private View view(KernelResource resource) {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
            if (closed) throw new IllegalStateException("borrow is closed");
            View view = views.get(resource);
            if (view == null || view.composite() != null)
                throw new IllegalArgumentException("resource is not borrowed");
            return view;
        }

        @Override
        public void close() {
            if (Thread.currentThread() != caller) throw new IllegalStateException("borrow thread changed");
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

        private void notifyReleased(PreparedResources owner) {
            if (releaseObserver == null) return;
            try {
                releaseObserver.accept(owner);
            } catch (Throwable ignored) { /* diagnostics must not alter lease cleanup */ }
        }

        private record SectionRange(int sectionIndex, long offset, long size, boolean validRange) {
        }

        private record ElfSupport(Object parserMetadata, SectionRange stringTable,
                                  SectionRange sectionNameTable) {
        }

        private record View(PreparedResources owner, long sourceOffset, long size,
                            ElfSupport elfSupport, BtfTable composite) {
        }

        private record OwnerOrder(PreparedResources owner, long logicalOffset, int encounter) {
        }
    }
}
