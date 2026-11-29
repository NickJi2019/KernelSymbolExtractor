package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.List;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import org.junit.jupiter.api.Test;

final class BtfMaterialTest {
    @Test void materialRequiresBytesExactlyWhenReady() {
        BtfData data = BtfData.copyOf(ByteBuffer.wrap(new byte[] {1}));
        assertThrows(ModelConstructionException.class, () -> new BtfMaterial(SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, BtfTarget.AARCH64_LE, SourceState.READY,
                new StableCode("btf.ready"), UInt64.fromBits(1), List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new BtfMaterial(SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, BtfTarget.AARCH64_LE, SourceState.BTF_ABSENT,
                new StableCode("btf.no_table"), UInt64.fromBits(1), List.of(), data));
        assertThrows(ModelConstructionException.class, () -> new BtfMaterial(SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, BtfTarget.AARCH64_LE, SourceState.READY,
                new StableCode("btf.ready"), null, List.of(), data));
    }

    @Test void compressedSourceMayBeSmallerThanExtractedBtf() {
        BtfData data = BtfData.copyOf(ByteBuffer.wrap(new byte[] {1, 2, 3}));
        BtfMaterial material = new BtfMaterial(SourceKind.ARM64_IMAGE, DetectedFormat.GZIP,
                BtfTarget.AARCH64_LE, SourceState.READY, new StableCode("btf.ready"),
                UInt64.fromBits(1), List.of(), data);
        assertEquals(3, material.data().size());
        assertEquals(UInt64.fromBits(1), material.sourceByteCount());
    }

    @Test void btfDataOwnsCopiedWindow() {
        byte[] bytes = {1, 2, 3};
        ByteBuffer window = ByteBuffer.wrap(bytes).position(1);
        BtfData data = BtfData.copyOf(window);
        bytes[1] = 99;
        assertEquals(2, data.size());
        assertEquals((byte) 2, data.asReadOnlyBuffer().get());
        assertThrows(ReadOnlyBufferException.class, () -> data.asReadOnlyBuffer().put((byte) 0));
        assertEquals(0, data.asReadOnlyBuffer().position());
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE,
                assertThrows(ModelConstructionException.class,
                    () -> BtfData.copyOf(ByteBuffer.allocate(0))).reason());
    }

    @Test void btfDataEnforcesExactMaxAndMaxPlusOne() {
        ByteBuffer window = ByteBuffer.allocate(BtfData.MAX_BYTES + 1);
        window.limit(BtfData.MAX_BYTES);
        assertEquals(BtfData.MAX_BYTES, BtfData.copyOf(window).size());
        window.limit(BtfData.MAX_BYTES + 1);
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE,
                assertThrows(ModelConstructionException.class,
                    () -> BtfData.copyOf(window)).reason());
    }

    @Test void byteChunkOwnsReadOnlyWindow() {
        ByteBuffer backing = ByteBuffer.allocate(4).put((byte) 1).put((byte) 2)
                .put((byte) 3).put((byte) 4).flip();
        ByteBuffer window = backing.asReadOnlyBuffer().position(1).limit(3);
        ByteChunk block = ByteChunk.copyOf(window);
        backing.put(1, (byte) 99);
        assertEquals(2, block.size());
        assertEquals((byte) 2, block.asReadOnlyBuffer().get());
        assertThrows(ReadOnlyBufferException.class,
                () -> block.asReadOnlyBuffer().put((byte) 5));
        assertThrows(IllegalArgumentException.class,
                () -> ByteChunk.copyOf(ByteBuffer.allocate(1)));
    }
}
