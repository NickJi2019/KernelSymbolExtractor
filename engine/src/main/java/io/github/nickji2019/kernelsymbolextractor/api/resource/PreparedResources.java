/*
 * Owns prepared resource views, root-source reads and release operations for one preparation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ImageSymbolIndex;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Single owner for a prepared root lease, derived resources, and preparation scratch. Resources
 * returned by {@link #resources()} are borrowed views: keep this owner open while they are read or
 * used by a blocking analysis. Closing waits for admitted reads and analysis borrows, then releases
 * owned resources in reverse acquisition order.
 */
public final class PreparedResources implements AutoCloseable {
    private final List<KernelResource> resources = new ArrayList<>();
    private final List<ResourceAttempt> attempts;
    private List<Releaser> releases;
    private Reader reader;
    private final long rootSourceSize;
    private final Object lock = new Object();
    private final Map<Thread, Integer> borrowers = new IdentityHashMap<>();
    private final Map<ElfSymbolTable, Object> elfCompanions = new IdentityHashMap<>();
    private Map<Arm64Image, ImageSymbolIndex> imageSymbols;
    // Only legacy bridge callers can supply arbitrary index or table metadata.
    private Map<KernelResource, Object> legacySymbolMetadata;
    private boolean closing, closed;
    private Thread closingThread;
    private int active;
    private IOException closeFailure;
    private Error closeFatal;

    /**
     * Creates a prepared resource owner with its attempts, reader, cleanup actions and root size.
     */
    PreparedResources(
            List<ResourceAttempt> attempts,
            Reader reader,
            List<Releaser> releases,
            long rootSourceSize) {
        this.attempts = List.copyOf(ModelSupport.require(attempts, "attempts"));
        this.reader = ModelSupport.require(reader, "reader");
        this.releases = List.copyOf(ModelSupport.require(releases, "releases"));
        if (rootSourceSize < 0) throw new IllegalArgumentException("rootSourceSize");
        this.rootSourceSize = rootSourceSize;
    }

    /** Checks that a resource range is contained in the root source. */
    private static void validateResourceRange(long size, long sourceOffset) {
        if (size < 0 || sourceOffset < 0 || (size > 0 && sourceOffset > Long.MAX_VALUE - size))
            throw new IllegalArgumentException("size/sourceOffset");
    }

    /** Maps an internal read fault to the IOException exposed by resource reads. */
    private static IOException publicReadFailure(PreparedResourcesAccess.ReadFault fault) {
        String code =
                switch (fault.kind()) {
                    case READ -> "resource.read_failed";
                    case DENIED -> "input.denied";
                    case SOURCE_CONTRACT -> "input.source_contract";
                    case RESOURCE -> "resource.scratch_failed";
                    case CANCELLED -> "resource.read_failed";
                };
        if (fault.kind() == PreparedResourcesAccess.ReadFaultKind.CANCELLED)
            Thread.currentThread().interrupt();
        return new IOException(code, fault.getCause());
    }

    /** Adds an ARM64 image view to this owner and records its source range. */
    Arm64Image addArm64Image(
            ResourceOrigin origin,
            long size,
            UInt64 declaredImageSize,
            Endianness endianness,
            long sourceOffset) {
        validateResourceRange(size, sourceOffset);
        Arm64Image resource =
                new Arm64Image(this, origin, size, declaredImageSize, endianness, sourceOffset);
        addResource(resource);
        return resource;
    }

    /** Adds a BTF view to this owner using the default section index. */
    BtfTable addBtfTable(
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            long sourceOffset) {
        return addBtfTable(origin, size, target, endianness, sourceOffset, -1);
    }

    /** Adds an ELF BTF view to this owner with its section index. */
    BtfTable addBtfTable(
            ResourceOrigin origin,
            long size,
            BtfTarget target,
            Endianness endianness,
            long sourceOffset,
            int sectionIndex) {
        validateResourceRange(size, sourceOffset);
        BtfTable resource =
                new BtfTable(this, origin, size, target, endianness, sourceOffset, sectionIndex);
        addResource(resource);
        return resource;
    }

    /** Adds a symbol text view with its address space and root-source offset. */
    SymbolText addSymbolText(
            ResourceOrigin origin, long size, AddressSpace addressSpace, long sourceOffset) {
        validateResourceRange(size, sourceOffset);
        SymbolText resource = new SymbolText(this, origin, size, addressSpace, sourceOffset);
        addResource(resource);
        return resource;
    }

    /** A missing entry means discovery was not requested. Empty discoveries retain their index. */
    Object embeddedKallsymsIndex(Arm64Image image) {
        synchronized (lock) {
            ImageSymbolIndex index = imageSymbols == null ? null : imageSymbols.get(image);
            if (index != null) return index;
            return legacySymbolMetadata == null ? null : legacySymbolMetadata.get(image);
        }
    }

    void setEmbeddedKallsymsIndex(Arm64Image image, Object index) {
        synchronized (lock) {
            if (embeddedKallsymsIndex(image) != null)
                throw new IllegalStateException("embedded index already set");
            if (index instanceof ImageSymbolIndex symbols) {
                if (imageSymbols == null) imageSymbols = new IdentityHashMap<>();
                imageSymbols.put(image, symbols);
            } else {
                retainLegacySymbolMetadata(image, ModelSupport.require(index, "index"));
            }
        }
    }

    private void retainLegacySymbolMetadata(KernelResource view, Object value) {
        if (legacySymbolMetadata == null) legacySymbolMetadata = new IdentityHashMap<>();
        legacySymbolMetadata.put(view, value);
    }

    /** Resolve bridge values outside the owner lock. Only a matching physical position is valid. */
    int symbolOrdinal(Arm64Image image, Object metadata) {
        if (!(metadata instanceof ImageSymbolIndex.Location location)) return -1;
        ImageSymbolIndex index;
        synchronized (lock) {
            index = imageSymbols == null ? null : imageSymbols.get(image);
        }
        int ordinal = location.getOrdinal();
        if (index == null || ordinal < 0 || ordinal >= index.getLocations().size()
                || index.getLocations().get(ordinal) != location)
            throw new IllegalArgumentException("foreign symbol location");
        return ordinal;
    }

    Object embeddedKallsymsMetadata(EmbeddedKallsymsTable table) {
        ImageSymbolIndex index;
        synchronized (lock) {
            if (table.ordinal() < 0) return legacySymbolMetadata.get(table);
            index = imageSymbols.get(table.image());
        }
        return index.getLocations().get(table.ordinal());
    }

    /** Adds an embedded kallsyms descriptor associated with the supplied image. */
    EmbeddedKallsymsTable addEmbeddedKallsymsTable(
            Arm64Image image,
            long count,
            EmbeddedKallsymsTable.Encoding encoding,
            List<EvidenceLocation.ArtifactByteRange> regions,
            Object metadata) {
        if (image.owner() != this) throw new IllegalArgumentException("foreign parent Image");
        EmbeddedKallsymsTable table =
                new EmbeddedKallsymsTable(image, count, encoding, regions, metadata);
        synchronized (lock) {
            addResource(table);
            if (table.ordinal() < 0) retainLegacySymbolMetadata(table, metadata);
        }
        return table;
    }

    /** Adds an iomem text resource to this owner. */
    IomemText addIomemText(ResourceOrigin origin, long size) {
        validateResourceRange(size, 0);
        IomemText resource = new IomemText(this, origin, size);
        addResource(resource);
        return resource;
    }

    /** Adds a device-tree blob view with its root-source and optional DTBO metadata. */
    FdtBlob addFdtBlob(
            ResourceOrigin origin,
            long size,
            long sourceOffset,
            Integer childIndex,
            FdtBlob.DtboEntry entry) {
        validateResourceRange(size, sourceOffset);
        FdtBlob resource = new FdtBlob(this, origin, size, sourceOffset, childIndex, entry);
        synchronized (lock) {
            if (closing || closed) throw new IllegalStateException("resources are closing");
            resources.add(resource);
        }
        return resource;
    }

    /**
     * Adds an ELF symbol table together with the parser support metadata needed for companion
     * sections.
     */
    ElfSymbolTable addElfSymbolTable(
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int elfMachine,
            Endianness endianness,
            long sourceOffset,
            Object support) {
        validateResourceRange(size, sourceOffset);
        ElfSymbolTable resource =
                new ElfSymbolTable(
                        this,
                        origin,
                        size,
                        sectionIndex,
                        sectionName,
                        elfMachine,
                        endianness,
                        sourceOffset);
        synchronized (lock) {
            elfCompanions.put(resource, ModelSupport.require(support, "support"));
        }
        addResource(resource);
        return resource;
    }

    /** Returns the companion data retained for an ELF symbol table, if present. */
    Object elfCompanion(ElfSymbolTable resource) {
        synchronized (lock) {
            return elfCompanions.get(resource);
        }
    }

    /** Adds an ELF data section with its address and root-source range. */
    ElfDataRegion addElfDataRegion(
            ResourceOrigin origin,
            long size,
            int sectionIndex,
            String sectionName,
            int elfMachine,
            Endianness endianness,
            UInt64 address,
            long sourceOffset) {
        validateResourceRange(size, sourceOffset);
        ElfDataRegion resource =
                new ElfDataRegion(
                        this,
                        origin,
                        size,
                        sectionIndex,
                        sectionName,
                        elfMachine,
                        endianness,
                        address,
                        sourceOffset);
        addResource(resource);
        return resource;
    }

    /** Registers a resource with this owner after checking ownership and range constraints. */
    private void addResource(KernelResource resource) {
        synchronized (lock) {
            if (closing || closed) throw new IllegalStateException("resources are closing");
            resources.add(resource);
        }
    }

    /**
     * Returns an immutable snapshot of the resource views prepared from this root. The views remain
     * owned by this object and are not detached copies.
     *
     * @return resource views in preparation order
     */
    public List<KernelResource> resources() {
        synchronized (lock) {
            return List.copyOf(resources);
        }
    }

    /**
     * Lists the outcomes of preparing this root input.
     *
     * @return immutable preparation attempts for this root
     */
    public List<ResourceAttempt> attempts() {
        return attempts;
    }

    /** Returns the total byte size of the root artifact source. */
    long rootSourceSize() {
        return rootSourceSize;
    }

    /** Admits the current thread to perform a read while the owner remains open. */
    void admitCall() {
        Thread current = Thread.currentThread();
        synchronized (lock) {
            if (closing || closed) throw new IllegalStateException("resources are closing");
            Integer count = borrowers.get(current);
            if (active == Integer.MAX_VALUE || (count != null && count == Integer.MAX_VALUE))
                throw new IllegalStateException("too many active resource calls");
            borrowers.put(current, count == null ? 1 : count + 1);
            active++;
        }
    }

    /** Releases one admitted read call for its calling thread. */
    void releaseCall(Thread caller) {
        if (Thread.currentThread() != caller)
            throw new IllegalStateException("borrow thread changed");
        synchronized (lock) {
            Integer count = borrowers.get(caller);
            if (count == null || count == 0) throw new IllegalStateException("borrow not active");
            if (count == 1) borrowers.remove(caller);
            else borrowers.put(caller, count - 1);
            active--;
            lock.notifyAll();
        }
    }

    /** Reads a resource range on behalf of a thread that has already been admitted. */
    ByteBuffer readAdmitted(long sourceOffset, long size, long offset, int length, Thread caller)
            throws IOException {
        return readAdmitted(sourceOffset, size, offset, length, caller, null);
    }

    void readIntoAdmitted(long sourceOffset, long size, long offset, ByteBuffer target, Thread caller)
            throws IOException {
        readAdmitted(sourceOffset, size, offset, target.remaining(), caller, target);
    }

    private ByteBuffer readAdmitted(long sourceOffset, long size, long offset, int length, Thread caller, ByteBuffer target)
            throws IOException {
        if (Thread.currentThread() != caller)
            throw new IllegalStateException("borrow thread changed");
        synchronized (lock) {
            if (closed || borrowers.getOrDefault(caller, 0) == 0)
                throw new IllegalStateException("borrow is not active");
            if (length < 1
                    || length > KernelResource.MAX_READ_BYTES
                    || offset < 0
                    || offset > size
                    || (long) length > size - offset)
                throw new IllegalArgumentException("read range");
        }
        ByteBuffer block;
        try {
            long absolute = Math.addExact(sourceOffset, offset);
            synchronized (reader) {
                if (target == null) block = reader.read(absolute, length);
                else {
                    // The fill caller ignores this return; only read callers need a result view.
                    block = target;
                    reader.readInto(absolute, target);
                    if (target.hasRemaining()) throw new PreparedResourcesAccess.ReadFault(
                            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                            new IOException("input.source_contract"));
                }
            }
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        } catch (ArithmeticException overflow) {
            throw new IOException("input.invalid_range", overflow);
        }
        if (block == null || (target == null && block.remaining() != length))
            throw new PreparedResourcesAccess.ReadFault(
                    PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                    new IOException("prepared reader returned null or a short block"));
        return block;
    }

    /** Reads a resource-relative range after validating it against the view and root source. */
    ByteBuffer readResource(long sourceOffset, long size, long offset, int length)
            throws IOException {
        Thread current = Thread.currentThread();
        synchronized (lock) {
            if (closing || closed) throw new IllegalStateException("resources are closed");
            if (length < 1
                    || length > KernelResource.MAX_READ_BYTES
                    || offset < 0
                    || offset > size
                    || (long) length > size - offset)
                throw new IllegalArgumentException("read range");
            Integer count = borrowers.get(current);
            if (active == Integer.MAX_VALUE || (count != null && count == Integer.MAX_VALUE))
                throw new IllegalStateException("too many active resource reads");
            borrowers.put(current, count == null ? 1 : count + 1);
            active++;
        }
        try {
            ByteBuffer block;
            try {
                synchronized (reader) {
                    ByteBuffer owned = ByteBuffer.allocate(length);
                    reader.readInto(Math.addExact(sourceOffset, offset), owned);
                    if (owned.hasRemaining()) throw new PreparedResourcesAccess.ReadFault(
                            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                            new IOException("input.source_contract"));
                    block = owned.flip().asReadOnlyBuffer();
                }
            } catch (UncheckedIOException failure) {
                IOException cause = failure.getCause();
                if (cause instanceof PreparedResourcesAccess.ReadFault fault)
                    throw publicReadFailure(fault);
                throw cause;
            }
            if (block == null || block.remaining() != length)
                throw new PreparedResourcesAccess.ReadFault(
                            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                            new IOException("input.source_contract"));
            return block;
        } finally {
            synchronized (lock) {
                active--;
                int count = borrowers.get(current) - 1;
                if (count == 0) borrowers.remove(current);
                else borrowers.put(current, count);
                lock.notifyAll();
            }
        }
    }

    /**
     * Closes the prepared root lease after active borrowers have returned. Calls from a thread
     * currently borrowing this owner are rejected to avoid self-deadlock. Repeated calls are safe
     * and repeat any recorded cleanup failure.
     *
     * @throws IOException if one or more owned resources fail to close
     * @throws IllegalStateException if called by an active borrower or reentrant close
     */
    @Override
    public void close() throws IOException {
        boolean interrupted = false;
        synchronized (lock) {
            if (borrowers.containsKey(Thread.currentThread()))
                throw new IllegalStateException("close from active resource borrow");
            if (closed) {
                if (closeFatal != null) throw closeFatal;
                if (closeFailure != null) throw closeFailure;
                return;
            }
            if (closing) {
                if (closingThread == Thread.currentThread())
                    throw new IllegalStateException("reentrant owner close");
                while (!closed)
                    try {
                        lock.wait();
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                if (interrupted) Thread.currentThread().interrupt();
                if (closeFatal != null) throw closeFatal;
                if (closeFailure != null) throw closeFailure;
                return;
            }
            closing = true;
            closingThread = Thread.currentThread();
            while (active != 0)
                try {
                    lock.wait();
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
        }
        IOException failure = null;
        Error fatal = null;
        for (int i = releases.size() - 1; i >= 0; i--)
            try {
                releases.get(i).close();
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            } catch (Error error) {
                if (fatal == null) fatal = error;
                else if (fatal != error) fatal.addSuppressed(error);
            } catch (Exception error) {
                IOException wrapped = new IOException("resource.cleanup_failed", error);
                if (failure == null) failure = wrapped;
                else failure.addSuppressed(wrapped);
            }
        synchronized (lock) {
            reader = null;
            releases = List.of();
            closeFailure = failure;
            closeFatal = fatal;
            closed = true;
            closingThread = null;
            lock.notifyAll();
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (fatal != null) {
            if (failure != null) fatal.addSuppressed(failure);
            throw fatal;
        }
        if (failure != null) throw failure;
    }

    /** Reads bytes from the root source for a requested offset and length. */
    @FunctionalInterface
    interface Reader {
        /** Reads bytes from the root source for the requested range. */
        ByteBuffer read(long offset, int length) throws IOException;
        default void readInto(long offset, ByteBuffer target) throws IOException {
            ByteBuffer part = read(offset, target.remaining());
            if (part == null || part.remaining() != target.remaining()) throw new PreparedResourcesAccess.ReadFault(
                            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                            new IOException("input.source_contract"));
            target.put(part.duplicate());
        }
    }

    /** Releases an owned resource or backing source. */
    @FunctionalInterface
    interface Releaser {
        /** Closes the owned backing resource. */
        void close() throws IOException;
    }
}
