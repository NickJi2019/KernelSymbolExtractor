package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Compiles and executes solely against the staged public Maven artifact. */
public final class AsyncExtractionTest {
    @org.junit.Rule public final org.junit.rules.TemporaryFolder directory = new org.junit.rules.TemporaryFolder();

    @Test(timeout = 15000) public void jdkSourcesReturnTheSynchronousFactsAndKeepCallerCursor() throws Exception {
        byte[] data = "ffffff8008001000 T sample\n".getBytes(StandardCharsets.US_ASCII);
        var file = directory.newFile("System.map").toPath();
        java.nio.file.Files.write(file, data);
        var buffer = ByteBuffer.allocateDirect(data.length + 4);
        buffer.position(2).put(data).limit(data.length + 2).position(2).mark();
        var roots = List.of(KernelSource.systemMap(file), KernelSource.systemMap(buffer));
        var query = FactQuery.symbol("sample", AddressSpace.STATIC_VIRTUAL);
        try (ExtractionTask task = KernelExtractors.extractAsync(roots, new ExtractionOptions(2), query)) {
            var result = task.await();
            assertTrue(result.result(query).usable());
            assertEquals(0xffffff8008001000L, result.result(query).candidates().get(0).value().value().toBits());
            assertEquals(ExtractionState.SUCCEEDED, task.progress().state());
            assertEquals(task.progress().totalUnits().getAsLong(), task.progress().completedUnits());
            assertEquals(KernelExtractors.extract(roots, new ExtractionOptions(1), query).result(query), result.result(query));
            assertEquals(2, buffer.position());
            assertEquals(data.length + 2, buffer.limit());
            assertEquals(2, buffer.reset().position());
            java.nio.file.Files.delete(file);
            buffer.put(2, (byte) 'x');
            assertEquals(0xffffff8008001000L, result.result(query).candidates().get(0).value().value().toBits());
        }
    }

    @Test(timeout = 15000) public void cancellationHasAConsistentPublicTerminalOutcome() throws Exception {
        var source = KernelSource.systemMap(ByteBuffer.wrap("ffffff8008001000 T sample\n".getBytes(StandardCharsets.US_ASCII)));
        var query = FactQuery.symbol("sample", AddressSpace.STATIC_VIRTUAL);
        try (ExtractionTask task = KernelExtractors.extractAsync(source, query)) {
            boolean accepted = task.cancel();
            if (accepted) {
                assertThrows(io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException.class, task::await);
                assertEquals(ExtractionState.CANCELLED, task.progress().state());
            } else {
                assertTrue(task.await().result(query).usable());
                assertEquals(ExtractionState.SUCCEEDED, task.progress().state());
            }
        }
    }
}
