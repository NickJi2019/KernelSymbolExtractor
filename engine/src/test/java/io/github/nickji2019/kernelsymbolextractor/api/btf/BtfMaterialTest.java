/*
 * Checks ownership, size, conversion-history, and chunk-copy contracts for BTF material.
 */

package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ReadOnlyBufferException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises byte ownership, size limits, and conversion provenance for BTF data and material. */
final class BtfMaterialTest {
    /** Checks that BTF material carries bytes if and only if its state is ready. */
    @Test
    void materialRequiresBytesExactlyWhenReady() {
        BtfData data = BtfData.copyOf(ByteBuffer.wrap(new byte[] {1}));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new BtfMaterial(
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF,
                                BtfTarget.AARCH64_LE,
                                SourceState.READY,
                                new StableCode("btf.ready"),
                                UInt64.fromBits(1),
                                List.of(),
                                null));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new BtfMaterial(
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF,
                                BtfTarget.AARCH64_LE,
                                SourceState.BTF_ABSENT,
                                new StableCode("btf.no_table"),
                                UInt64.fromBits(1),
                                List.of(),
                                data));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new BtfMaterial(
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF,
                                BtfTarget.AARCH64_LE,
                                SourceState.READY,
                                new StableCode("btf.ready"),
                                null,
                                List.of(),
                                data));
    }

    /** Checks that compressed BTF source bytes may be smaller than the extracted table. */
    @Test
    void compressedSourceMayBeSmallerThanExtractedBtf() {
        BtfData data = BtfData.copyOf(ByteBuffer.wrap(new byte[] {1, 2, 3}));
        BtfMaterial material =
                new BtfMaterial(
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.GZIP,
                        BtfTarget.AARCH64_LE,
                        SourceState.READY,
                        new StableCode("btf.ready"),
                        UInt64.fromBits(1),
                        List.of(),
                        data);
        assertEquals(3, material.data().size());
        assertEquals(UInt64.fromBits(1), material.sourceByteCount());
    }

    /** Checks that BTF data copies and owns the requested byte window. */
    @Test
    void btfDataOwnsCopiedWindow() {
        byte[] bytes = {1, 2, 3};
        ByteBuffer window = ByteBuffer.wrap(bytes).position(1);
        BtfData data = BtfData.copyOf(window);
        bytes[1] = 99;
        assertEquals(2, data.size());
        assertEquals((byte) 2, data.asReadOnlyBuffer().get());
        assertThrows(ReadOnlyBufferException.class, () -> data.asReadOnlyBuffer().put((byte) 0));
        assertEquals(0, data.asReadOnlyBuffer().position());
        assertEquals(
                ModelConstructionException.Reason.INVALID_VALUE,
                assertThrows(
                                ModelConstructionException.class,
                                () -> BtfData.copyOf(ByteBuffer.allocate(0)))
                        .reason());
    }

    /**
     * Checks the Java-int representation ceiling and copies valid table data beyond the former
     * limit.
     */
    @Test
    void btfDataMaxIsJavaIntRepresentationAndFormerLimitPlusOneCopiesValidTableBytes()
            throws NoSuchAlgorithmException {
        assertEquals(Integer.MAX_VALUE, BtfData.MAX_BYTES);
        int formerLimitPlusOne = 134_217_729;
        int typeLength = 16;
        int stringLength = formerLimitPlusOne - 24 - typeLength;
        ByteBuffer window = ByteBuffer.allocate(formerLimitPlusOne).order(ByteOrder.LITTLE_ENDIAN);
        window.putShort(0, (short) 0xeb9f).put(2, (byte) 1).put(3, (byte) 0);
        window.putInt(4, 24)
                .putInt(8, 0)
                .putInt(12, typeLength)
                .putInt(16, typeLength)
                .putInt(20, stringLength);
        window.putInt(24, 1).putInt(28, 1 << 24).putInt(32, 4).putInt(36, 32);
        window.put(40, (byte) 0)
                .put(41, (byte) 'i')
                .put(42, (byte) 'n')
                .put(43, (byte) 't')
                .put(44, (byte) 0);

        MessageDigest sourceDigest = MessageDigest.getInstance("SHA-256");
        sourceDigest.update(window.asReadOnlyBuffer());
        byte[] expectedDigest = sourceDigest.digest();
        BtfData data = BtfData.copyOf(window.asReadOnlyBuffer());
        ByteBuffer copied = data.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(formerLimitPlusOne, data.size());
        assertEquals(0xeb9f, Short.toUnsignedInt(copied.getShort(0)));
        assertEquals(24, copied.getInt(4));
        assertEquals(typeLength, copied.getInt(12));
        assertEquals(stringLength, copied.getInt(20));
        assertEquals(1, copied.getInt(24));
        assertEquals(1 << 24, copied.getInt(28));
        assertEquals(4, copied.getInt(32));
        assertEquals(32, copied.getInt(36));
        assertEquals((byte) 'i', copied.get(41));
        assertEquals((byte) 't', copied.get(43));
        assertEquals((byte) 0, copied.get(44));
        assertEquals((byte) 0, copied.get(formerLimitPlusOne - 1));
        MessageDigest copyDigest = MessageDigest.getInstance("SHA-256");
        copyDigest.update(copied);
        assertArrayEquals(expectedDigest, copyDigest.digest());
    }

    /** Checks preservation of all seventeen immutable BTF conversion steps in the source report. */
    @Test
    void btfMaterialAndSourceReportPreserveSeventeenImmutableConversionSteps() {
        ArrayList<ArtifactConversionStep> steps = new ArrayList<>();
        for (int i = 0; i < 17; i++)
            steps.add(
                    new ArtifactConversionStep(
                            ArtifactConversionOperation.IMAGE_BTF_SLICE,
                            UInt64.fromBits(i),
                            UInt64.fromBits(1),
                            DetectedFormat.RAW_BTF,
                            UInt64.fromBits(1)));
        BtfData data = BtfData.copyOf(ByteBuffer.wrap(new byte[] {1}));
        BtfMaterial material =
                new BtfMaterial(
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        BtfTarget.AARCH64_LE,
                        SourceState.READY,
                        new StableCode("btf.ready"),
                        UInt64.fromBits(1),
                        steps,
                        data);
        SourceReport report =
                new SourceReport(
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        UInt64.fromBits(1),
                        new StableCode("btf.ready"),
                        steps,
                        List.of());
        steps.clear();
        assertEquals(17, material.conversionSteps().size());
        assertEquals(17, report.conversionSteps().size());
        assertThrows(UnsupportedOperationException.class, material.conversionSteps()::clear);
        assertThrows(UnsupportedOperationException.class, report.conversionSteps()::clear);
    }

    /** Checks that a byte chunk exposes a read-only view over its owned window. */
    @Test
    void byteChunkOwnsReadOnlyWindow() {
        ByteBuffer backing =
                ByteBuffer.allocate(4)
                        .put((byte) 1)
                        .put((byte) 2)
                        .put((byte) 3)
                        .put((byte) 4)
                        .flip();
        ByteBuffer window = backing.asReadOnlyBuffer().position(1).limit(3);
        ByteChunk block = ByteChunk.copyOf(window);
        backing.put(1, (byte) 99);
        assertEquals(2, block.size());
        assertEquals((byte) 2, block.asReadOnlyBuffer().get());
        assertThrows(ReadOnlyBufferException.class, () -> block.asReadOnlyBuffer().put((byte) 5));
        assertThrows(
                IllegalArgumentException.class, () -> ByteChunk.copyOf(ByteBuffer.allocate(1)));
    }

    /**
     * Checks that the BTF fill bridge copies exact chunks and never publishes an incomplete table.
     */
    @Test
    void btfFillBridgeCopiesExactChunksAndDoesNotPublishPartialTables() {
        byte[] expected = new byte[ByteChunk.MAX_BYTES + 37];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) (i * 31 + 7);
        ByteBuffer source = ByteBuffer.wrap(expected).asReadOnlyBuffer();
        List<Long> offsets = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();
        BtfData filled =
                BtfDataFillBridge.copyFrom(
                        expected.length,
                        (offset, length) -> {
                            offsets.add(offset);
                            lengths.add(length);
                            ByteBuffer block = source.duplicate();
                            block.position(Math.toIntExact(offset))
                                    .limit(Math.toIntExact(offset) + length);
                            return ByteChunk.copyOf(block.slice().asReadOnlyBuffer());
                        });
        assertEquals(List.of(0L, (long) ByteChunk.MAX_BYTES), offsets);
        assertEquals(List.of(ByteChunk.MAX_BYTES, 37), lengths);
        ByteBuffer actual = filled.asReadOnlyBuffer();
        byte[] copied = new byte[actual.remaining()];
        actual.get(copied);
        assertArrayEquals(expected, copied);
        assertThrows(ReadOnlyBufferException.class, () -> filled.asReadOnlyBuffer().put((byte) 1));

        IllegalStateException readerFailure = new IllegalStateException("read failed");
        assertSame(
                readerFailure,
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                BtfDataFillBridge.copyFrom(
                                        1,
                                        (offset, length) -> {
                                            throw readerFailure;
                                        })));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        BtfDataFillBridge.copyFrom(
                                2,
                                (offset, length) ->
                                        ByteChunk.copyOf(
                                                ByteBuffer.allocate(1).asReadOnlyBuffer())));
        assertThrows(
                ModelConstructionException.class,
                () -> BtfDataFillBridge.copyFrom(0, (offset, length) -> null));
    }
}
