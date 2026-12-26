package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;

import java.io.IOException;
import java.nio.ByteBuffer;

public class FirstSymbol {
    public static ArtifactSource snapshot(byte[] input) {
        byte[] bytes = input.clone();
        return () -> new ArtifactSource.ReadLease() {
            public long size() {
                return bytes.length;
            }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > bytes.length - length) {
                    throw new IOException("Invalid read range");
                }
                var window = ByteBuffer.wrap(bytes, (int) offset, length);
                return ByteChunk.copyOf(window.asReadOnlyBuffer());
            }

            public void close() {
            }
        };
    }

    public static String lookup(ArtifactSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
        var result = report.result(query);
        if (!result.usable()) {
            return result.state() + " (complete=" + result.complete() + ")";
        }
        var address = result.candidates().get(0).value();
        return "0x" + Long.toUnsignedString(address.value().toBits(), 16);
    }
}
