package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ReadOnlyBufferException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdkBytesContractTest {
    private static final byte[] MAP = "0000000000001000 T sample\n".getBytes(StandardCharsets.UTF_8);
    @TempDir Path directory;

    @Test void memoryWindowPreservesCallerStateAndPublicReadsOutliveTheBorrow() throws Exception {
        for (boolean direct : List.of(false, true)) {
            ByteBuffer input = direct ? ByteBuffer.allocateDirect(MAP.length + 4) : ByteBuffer.allocate(MAP.length + 4);
            input.position(2).put(MAP).limit(2 + MAP.length).position(2).mark();
            input.order(ByteOrder.LITTLE_ENDIAN);
            KernelSource source = KernelSource.systemMap(input);
            // Only cursor metadata may change while the underlying bytes are borrowed.
            input.position(3);
            ByteBuffer result;
            KernelResource resource;
            var ready = assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(source));
            try (var owner = ready.resources()) {
                resource = owner.resources().get(0);
                assertSame(source, resource.origin().root());
                assertEquals(MAP.length, resource.size());
                result = resource.readFully(0, MAP.length);
                assertEquals(0, result.position());
                assertTrue(result.isReadOnly());
                assertArrayEquals(MAP, bytes(result));
                assertThrows(IllegalArgumentException.class, () -> resource.readFully(0, 0));
                assertThrows(IllegalArgumentException.class, () -> resource.readFully(Long.MAX_VALUE, 1));
            }
            assertThrows(IllegalStateException.class, () -> resource.readFully(0, 1));
            input.put(2, (byte) 'x'); // The borrow has ended; the output must remain independent.
            assertArrayEquals(MAP, bytes(result));
            assertEquals(ByteOrder.LITTLE_ENDIAN, input.order());
            assertEquals(3, input.position());
            assertEquals(2, input.reset().position());
        }
    }

    @Test void asyncKeepsCapturedWindowAndSourceIdentityUntilTerminal() throws Exception {
        ByteBuffer input = ByteBuffer.allocateDirect(MAP.length + 4).order(ByteOrder.LITTLE_ENDIAN);
        input.position(2).put(MAP).limit(MAP.length + 2).position(2).mark();
        KernelSource source = KernelSource.systemMap(input);
        var query = io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery.symbol(
                "sample", io.github.nickji2019.kernelsymbolextractor.api.AddressSpace.STATIC_VIRTUAL);
        // Cursor changes after factory creation must not change the captured source window.
        input.position(3);
        var expected = KernelExtractors.extract(source, query).result(query);
        assertTrue(expected.usable());
        try (var task = KernelExtractors.extractAsync(List.of(source, source),
                new io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionOptions(2), query)) {
            var result = task.await();
            assertEquals(expected, result.result(query));
            assertEquals(1, task.progress().sources().size());
            assertEquals(io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionState.SUCCEEDED,
                    task.progress().state());
            assertEquals(3, input.position());
            assertEquals(MAP.length + 2, input.limit());
            assertEquals(ByteOrder.LITTLE_ENDIAN, input.order());
            assertEquals(2, input.reset().position());
            input.put(2, (byte) 'x');
            assertEquals(expected, result.result(query));
        }
    }

    @Test void pathOpeningIsLazyAndFileResultsRemainValidAfterCloseAndDeletion() throws Exception {
        Path path = directory.resolve("input.map");
        KernelSource source = KernelSource.systemMap(path);
        Files.write(path, MAP);
        ByteBuffer result;
        var ready = assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(source));
        try (var owner = ready.resources()) {
            result = owner.resources().get(0).readFully(0, MAP.length);
        }
        Files.delete(path);
        assertArrayEquals(MAP, bytes(result));
        assertInstanceOf(PreparationOutcome.Failed.class, KernelResources.prepare(source));
    }

    @Test void publicChunkModelsSnapshotWritableInputsAndKeepStableEquality() {
        byte[] array = {9, 1, 2, 3, 8};
        ByteBuffer input = ByteBuffer.wrap(array).position(1).limit(4);
        var event = new DeviceTreeRecord.PropertyChunk("/", "value", UInt64.fromBits(0), input);
        var equal = new DeviceTreeRecord.PropertyChunk("/", "value", UInt64.fromBits(0), input);
        var tuple = new DeviceTreeRecord.RegTupleChunk("/", UInt64.fromBits(0), UInt64.fromBits(0), input);
        int hash = event.hashCode();
        array[1] = 7;
        event.bytes().position(2);
        assertEquals(equal, event);
        assertEquals(hash, event.hashCode());
        assertEquals(0, event.bytes().position());
        assertArrayEquals(new byte[] {1, 2, 3}, bytes(event.bytes()));
        assertArrayEquals(new byte[] {1, 2, 3}, bytes(tuple.bytes()));
        assertEquals(1, input.position());
        assertThrows(ReadOnlyBufferException.class, () -> event.bytes().put(0, (byte) 0));
    }

    @Test void btfMaterialSnapshotsInputAndRejectsUnsupportedConversionKinds() {
        ByteBuffer input = ByteBuffer.wrap(new byte[] {1, 2, 3});
        var material = new BtfMaterial(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE, SourceState.READY, new StableCode("btf.ready"),
                UInt64.fromBits(3), List.of(), input);
        int hash = material.hashCode();
        input.put(0, (byte) 9);
        material.data().position(2);
        assertEquals(hash, material.hashCode());
        assertArrayEquals(new byte[] {1, 2, 3}, bytes(material.data()));
        assertInstanceOf(BtfConversionOutcome.Rejected.class,
                KernelBtfConversions.convert(KernelSource.systemMap(ByteBuffer.wrap(MAP)), BtfTarget.AARCH64_LE));
        assertInstanceOf(BtfConversionOutcome.Rejected.class,
                KernelBtfConversions.convert(KernelSource.rawBtf(input, BtfTarget.AARCH64_LE), BtfTarget.AARCH64_BE));
    }

    private static byte[] bytes(ByteBuffer input) {
        byte[] result = new byte[input.remaining()];
        input.duplicate().get(result);
        return result;
    }
}
