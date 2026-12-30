package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.JdkSources;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;

/** Measures repeated fills through the real source reader; destinations are caller-owned. */
public final class ReadIntoProfile {
    public static void main(String[] args) throws Exception {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (boolean direct : new boolean[] {false, true}) {
            ByteBuffer source = direct ? ByteBuffer.allocateDirect(65536) : ByteBuffer.allocate(65536);
            source.put(0, (byte) 42);
            try (var lease = JdkSources.from(source).openRead()) {
                var reader = SourceReader.Companion.fromLease(lease, new OperationCheckpoint());
                ByteBuffer target = ByteBuffer.allocate(65536);
                for (int i = 0; i < 10000; i++) { target.clear(); reader.readInto(0, target); }
                long allocated = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
                long start = System.nanoTime();
                long check = 0;
                for (int i = 0; i < 100000; i++) {
                    target.clear(); reader.readInto(0, target); check += target.get(0);
                }
                if (check != 4200000 || source.position() != 0 || target.position() != 65536)
                    throw new AssertionError("fill contract");
                System.out.println("direct=" + direct + " iterations=100000 nanos=" + (System.nanoTime() - start)
                        + " allocated=" + (bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - allocated));
            }
        }
    }
}
