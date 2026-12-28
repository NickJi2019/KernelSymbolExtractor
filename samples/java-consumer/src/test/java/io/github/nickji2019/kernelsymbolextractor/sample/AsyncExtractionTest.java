package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/** Compiles and executes solely against the staged public Maven artifact. */
public final class AsyncExtractionTest {
    @Test(timeout = 15000) public void twoSourcesRunConcurrentlyAndReturnTheSynchronousFacts() throws Exception {
        CountDownLatch opened = new CountDownLatch(2), release = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        var roots = List.of(KernelSource.systemMap(source(opened, release, closed)),
                KernelSource.systemMap(source(opened, release, closed)));
        var query = FactQuery.symbol("sample", AddressSpace.STATIC_VIRTUAL);
        try (ExtractionTask task = KernelExtractors.extractAsync(roots, new ExtractionOptions(2), query)) {
            assertTrue(opened.await(5, TimeUnit.SECONDS));
            assertEquals(ExtractionState.RUNNING, task.progress().state());
            release.countDown();
            var result = task.await();
            assertTrue(result.result(query).usable());
            assertEquals(2, closed.get());
            assertEquals(ExtractionState.SUCCEEDED, task.progress().state());
            assertEquals(task.progress().totalUnits().getAsLong(), task.progress().completedUnits());
            assertEquals(KernelExtractors.extract(roots, new ExtractionOptions(1), query).result(query), result.result(query));
        } finally { release.countDown(); }
    }

    private static ArtifactSource source(CountDownLatch opened, CountDownLatch release, AtomicInteger closed) {
        byte[] bytes = "ffffff8008001000 T sample\n".getBytes(StandardCharsets.US_ASCII);
        return new ArtifactSource() {
            public ReadLease openRead() throws java.io.IOException {
                opened.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("test timeout");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt(); throw new java.io.IOException(interrupted);
                }
                return new ReadLease() {
                    public long size() { return bytes.length; }
                    public ByteChunk readFully(long offset, int length) {
                        return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer());
                    }
                    public void close() { closed.incrementAndGet(); }
                };
            }
        };
    }
}
