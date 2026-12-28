/*
 * Tests composite prepared-resource composition, admission, reads, and cleanup behavior.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.PreparedCloseProbe;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Checks the reviewed composite BTF resource contract and its owner lifecycle. */
final class PreparedResourceCompositionTest {
    /** Creates a prepared ARM64 image over test bytes and counts reads. */
    private static PreparedOwner preparedImage(byte[] data, AtomicInteger reads) {
        return preparedImage(data, reads, () -> {});
    }

    /** Creates a prepared image with an optional action immediately before each read. */
    private static PreparedOwner preparedImage(
            byte[] data, AtomicInteger reads, Runnable beforeRead) {
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(),
                        data.length,
                        (offset, length) -> {
                            reads.incrementAndGet();
                            beforeRead.run();
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        },
                        List.of());
        return new PreparedOwner(
                owner,
                PreparedResourcesAccess.addArm64Image(
                        owner,
                        testOrigin(data.length),
                        data.length,
                        UInt64.fromBits(data.length),
                        Endianness.LITTLE,
                        0));
    }

    /** Creates a test resource origin with the supplied logical size. */
    private static ResourceOrigin testOrigin(long size) {
        ArtifactSource source =
                () -> {
                    throw new IOException("test origin is not opened");
                };
        return new ResourceOrigin(
                TestSources.borrow(source),
                SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(0),
                UInt64.fromBits(size),
                List.of(),
                List.of());
    }

    /** Copies the bytes exposed by a chunk for assertions. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    /** Verifies the composite BTF API exposes only the reviewed fragment factory shape. */
    @Test
    void compositeBtfApiHasOnlyTheReviewedFragmentFactoryShape() throws Exception {
        assertTrue(BtfTable.Fragment.class.isRecord());
        assertArrayEquals(
                new Class<?>[] {KernelResource.class, long.class, long.class, long.class},
                java.util.Arrays.stream(BtfTable.Fragment.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getType)
                        .toArray(Class<?>[]::new));
        assertEquals(
                BtfTable.class,
                BtfTable.class
                        .getMethod(
                                "compose",
                                BtfTarget.class,
                                Endianness.class,
                                long.class,
                                List.class)
                        .getReturnType());
    }

    /** Verifies a composite BTF read splits across owners and never reads across a gap. */
    @Test
    void compositeBtfPublicReadSplitsAcrossOwnersAndNeverReadsAcrossGap() throws Exception {
        String fixturePath = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR");
        assumeTrue(
                fixturePath != null && Files.isDirectory(Path.of(fixturePath)),
                "external BTF-MULTI fixture directory is not configured");
        Path fixtureDir = Path.of(fixturePath);
        byte[] tableBytes =
                Files.readAllBytes(fixtureDir.resolve("synthetic-complete-one-table.btf"));
        byte[] splitFirst = Files.readAllBytes(fixtureDir.resolve("split-fragment-0.bin"));
        byte[] splitSecond = Files.readAllBytes(fixtureDir.resolve("split-fragment-1.bin"));
        byte[] gapFirst = Files.readAllBytes(fixtureDir.resolve("gap-fragment-0.bin"));
        byte[] gapSecond = Files.readAllBytes(fixtureDir.resolve("gap-fragment-1.bin"));
        assertEquals(82, tableBytes.length);
        assertArrayEquals(Arrays.copyOfRange(tableBytes, 0, 19), splitFirst);
        assertArrayEquals(Arrays.copyOfRange(tableBytes, 19, 82), splitSecond);
        assertArrayEquals(splitFirst, gapFirst);
        assertArrayEquals(splitSecond, gapSecond);
        byte[] firstBytes = tableBytes.clone();
        byte[] secondBytes = tableBytes.clone();
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        PreparedOwner first = preparedImage(firstBytes, firstReads);
        PreparedOwner second = preparedImage(secondBytes, secondReads);
        try (PreparedResources firstOwner = first.owner();
                PreparedResources secondOwner = second.owner()) {
            BtfTable split =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            82,
                            List.of(
                                    new BtfTable.Fragment(first.image(), 0, 0, 19),
                                    new BtfTable.Fragment(second.image(), 19, 19, 63)));
            assertThrows(IllegalStateException.class, split::owner);
            assertThrows(IllegalStateException.class, split::sourceOffset);
            assertEquals(82, split.size());
            assertArrayEquals(tableBytes, bytes(split.readFully(0, 82)));
            assertEquals(1, firstReads.get());
            assertEquals(1, secondReads.get());

            BtfTable sameOwner =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            82,
                            List.of(
                                    new BtfTable.Fragment(first.image(), 0, 0, 19),
                                    new BtfTable.Fragment(first.image(), 19, 19, 63)));
            assertArrayEquals(tableBytes, bytes(sameOwner.readFully(0, 82)));

            BtfTable gapped =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            83,
                            List.of(
                                    new BtfTable.Fragment(first.image(), 0, 0, 19),
                                    new BtfTable.Fragment(second.image(), 19, 20, 63)));
            int readsBeforeGap = firstReads.get() + secondReads.get();
            assertThrows(IllegalArgumentException.class, () -> gapped.readFully(18, 3));
            assertEquals(readsBeforeGap, firstReads.get() + secondReads.get());
            assertThrows(IllegalArgumentException.class, () -> gapped.readFully(19, 1));
            assertArrayEquals(splitSecond, bytes(gapped.readFully(20, 63)));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    8,
                                    List.of(
                                            new BtfTable.Fragment(first.image(), 0, 0, 4),
                                            new BtfTable.Fragment(first.image(), 2, 4, 4))));
        }
    }

    /** Verifies failed composite admission rolls back before any leaf source is read. */
    @Test
    void compositeAdmissionFailureRollsBackBeforeAnyLeafRead() throws Exception {
        byte[] firstBytes = new byte[82];
        byte[] middleBytes = new byte[82];
        byte[] secondBytes = new byte[82];
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger middleReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        PreparedOwner first = preparedImage(firstBytes, firstReads);
        PreparedOwner middle = preparedImage(middleBytes, middleReads);
        PreparedOwner second = preparedImage(secondBytes, secondReads);
        second.owner().close();
        try (PreparedResources firstOwner = first.owner();
                PreparedResources middleOwner = middle.owner();
                PreparedResources secondOwner = second.owner()) {
            BtfTable split =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            3,
                            List.of(
                                    new BtfTable.Fragment(first.image(), 0, 0, 1),
                                    new BtfTable.Fragment(middle.image(), 0, 1, 1),
                                    new BtfTable.Fragment(second.image(), 0, 2, 1)));
            ArrayList<PreparedResources> rollbackOrder = new ArrayList<>();
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            PreparedResourcesAccess.borrowWithReleaseObserver(
                                    List.of(split), rollbackOrder::add));
            assertEquals(0, firstReads.get());
            assertEquals(0, middleReads.get());
            assertEquals(0, secondReads.get());
            assertEquals(List.of(middleOwner, firstOwner), rollbackOrder);
        }
    }

    /**
     * Verifies composite borrowing admits owners in logical order and closes them in reverse order.
     */
    @Test
    void compositeBorrowUsesLogicalOwnerOrderAndClosesInReverse() throws Exception {
        byte[] data = new byte[16];
        PreparedOwner first = preparedImage(data, new AtomicInteger());
        PreparedOwner second = preparedImage(data, new AtomicInteger());
        try (PreparedResources firstOwner = first.owner();
                PreparedResources secondOwner = second.owner()) {
            BtfTable composite =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            2,
                            List.of(
                                    new BtfTable.Fragment(second.image(), 0, 0, 1),
                                    new BtfTable.Fragment(first.image(), 0, 1, 1)));
            ArrayList<PreparedResources> releaseOrder = new ArrayList<>();
            PreparedResourcesAccess.CallBorrow borrow =
                    PreparedResourcesAccess.borrowWithReleaseObserver(
                            List.of(composite), releaseOrder::add);
            borrow.close();
            assertEquals(
                    List.of(firstOwner, secondOwner),
                    releaseOrder,
                    "normal teardown releases owners in reverse admission order");
            assertThrows(IllegalStateException.class, () -> borrow.readFully(composite, 0, 1));
            firstOwner.close();
            secondOwner.close();
        }
    }

    /**
     * Verifies the composite factory rejects invalid ranges, ordering, and nested fragment tables.
     */
    @Test
    void compositeFactoryRejectsInvalidRangesOrderingAndNestedTables() throws Exception {
        byte[] data = new byte[16];
        PreparedOwner prepared = preparedImage(data, new AtomicInteger());
        try (PreparedResources owner = prepared.owner()) {
            Arm64Image image = prepared.image();
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(new BtfTable.Fragment(image, 0, 0, 0))));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(new BtfTable.Fragment(image, 16, 0, 1))));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(new BtfTable.Fragment(image, 0, 15, 2))));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(
                                            new BtfTable.Fragment(image, 0, 4, 2),
                                            new BtfTable.Fragment(image, 2, 0, 2))));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(
                                            new BtfTable.Fragment(image, 0, 0, 4),
                                            new BtfTable.Fragment(image, 2, 4, 4))));
            BtfTable leaf =
                    PreparedResourcesAccess.addBtfTable(
                            owner, testOrigin(16), 16, BtfTarget.AARCH64_LE, Endianness.LITTLE, 0);
            BtfTable nested =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            1,
                            List.of(new BtfTable.Fragment(image, 0, 0, 1)));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            BtfTable.compose(
                                    BtfTarget.AARCH64_LE,
                                    Endianness.LITTLE,
                                    16,
                                    List.of(new BtfTable.Fragment(nested, 0, 0, 1))));
            assertEquals(16, leaf.size());
        }
    }

    /** Verifies all owners are admitted before a composite borrow performs its first read. */
    @Test
    void compositeBorrowAdmitsAllOwnersBeforeTheFirstRead() throws Exception {
        byte[] data = new byte[16];
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        PreparedOwner second = preparedImage(data, secondReads);
        var closer = new PreparedCloseProbe(second.owner());
        PreparedOwner first = preparedImage(data, firstReads, closer::startAndAwaitWait);
        try (PreparedResources firstOwner = first.owner();
                PreparedResources secondOwner = second.owner()) {
            BtfTable split =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            2,
                            List.of(
                                    new BtfTable.Fragment(first.image(), 0, 0, 1),
                                    new BtfTable.Fragment(second.image(), 0, 1, 1)));
            try {
                assertEquals(2, split.readFully(0, 2).remaining());
            } finally {
                closer.awaitCompletion();
            }
            assertEquals(1, firstReads.get());
            assertEquals(1, secondReads.get());
        }
    }

    /** Verifies composite reads preserve ordinary source failure codes. */
    @Test
    void compositePublicReadPreservesOrdinarySourceFailureCodes() throws Exception {
        for (PreparedResourcesAccess.ReadFaultKind kind :
                List.of(
                        PreparedResourcesAccess.ReadFaultKind.READ,
                        PreparedResourcesAccess.ReadFaultKind.DENIED,
                        PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT)) {
            PreparedResources owner =
                    PreparedResourcesAccess.create(
                            List.of(),
                            16,
                            (offset, length) -> {
                                throw new UncheckedIOException(
                                        new PreparedResourcesAccess.ReadFault(
                                                kind, new IOException("synthetic")));
                            },
                            List.of());
            ResourceOrigin origin = testOrigin(16);
            Arm64Image image =
                    PreparedResourcesAccess.addArm64Image(
                            owner, origin, 16, UInt64.fromBits(16), Endianness.LITTLE, 0);
            BtfTable composite =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            2,
                            List.of(
                                    new BtfTable.Fragment(image, 0, 0, 1),
                                    new BtfTable.Fragment(image, 2, 1, 1)));
            try (owner) {
                IOException failure =
                        assertThrows(IOException.class, () -> composite.readFully(0, 1));
                assertEquals(
                        switch (kind) {
                            case READ -> "resource.read_failed";
                            case DENIED -> "input.denied";
                            case SOURCE_CONTRACT -> "input.source_contract";
                            case RESOURCE -> "resource.scratch_failed";
                            case CANCELLED -> "resource.read_failed";
                        },
                        failure.getMessage());
            }
        }

        for (boolean returnNull : List.of(true, false)) {
            int requestedLength = returnNull ? 1 : 2;
            PreparedResources owner =
                    PreparedResourcesAccess.create(
                            List.of(),
                            16,
                            (offset, length) ->
                                    returnNull
                                            ? null
                                            : ModelSupport.copyBytes(
                                                    ByteBuffer.wrap(new byte[] {1})
                                                            .asReadOnlyBuffer()),
                            List.of());
            Arm64Image image =
                    PreparedResourcesAccess.addArm64Image(
                            owner, testOrigin(16), 16, UInt64.fromBits(16), Endianness.LITTLE, 0);
            BtfTable composite =
                    BtfTable.compose(
                            BtfTarget.AARCH64_LE,
                            Endianness.LITTLE,
                            requestedLength,
                            List.of(new BtfTable.Fragment(image, 0, 0, requestedLength)));
            try (owner) {
                IOException failure =
                        assertThrows(
                                IOException.class, () -> composite.readFully(0, requestedLength));
                assertEquals("input.source_contract", failure.getMessage());
            }
        }
    }

    /** Pairs a prepared resource owner with the ARM64 image that uses it. */
    private record PreparedOwner(PreparedResources owner, Arm64Image image) {}
}
