/*
 * Demonstrates looking up a symbol from an in-memory artifact snapshot.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Provides the first-symbol example's source snapshot and lookup entry points. */
public class FirstSymbol {
    /** Creates a read-only artifact source over the supplied byte snapshot. */
    public static ArtifactSource snapshot(byte[] input) {
        byte[] bytes = input.clone();
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the snapshot length. */
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads the requested snapshot range into a byte chunk. */
                    public ByteChunk readFully(long offset, int length) throws IOException {
                        if (offset < 0
                                || length < 1
                                || length > ByteChunk.MAX_BYTES
                                || offset > bytes.length - length) {
                            throw new IOException("Invalid read range");
                        }
                        var window = ByteBuffer.wrap(bytes, (int) offset, length);
                        return ByteChunk.copyOf(window.asReadOnlyBuffer());
                    }

                    /** Implements the close contract without releasing any resources. */
                    public void close() {}
                };
    }

    /** Looks up a symbol by name and returns a display string for its address or failure. */
    public static String lookup(ArtifactSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
        var result = report.result(query);
        if (!result.usable()) {
            var message = new StringBuilder(explain(result));
            for (var candidate : result.candidates()) {
                long bits = candidate.value().value().toBits();
                message.append("\n  candidate = 0x").append(Long.toUnsignedString(bits, 16));
            }
            return message.toString();
        }
        var address = result.candidates().get(0).value();
        return "0x" + Long.toUnsignedString(address.value().toBits(), 16);
    }

    /** Explain an unusable result without guessing which candidate to trust. */
    public static String explain(FactResult<?> result) {
        var message =
                new StringBuilder()
                        .append(result.state())
                        .append(" (complete=")
                        .append(result.complete())
                        .append(")");
        for (var attempt : result.attempts()) {
            message.append("\n  ").append(attempt.state());
            if (!"none".equals(attempt.reason().value())) {
                message.append(" ").append(attempt.reason());
            }
        }
        for (var diagnostic : result.diagnostics()) {
            message.append("\n  diagnostic = ").append(diagnostic);
        }
        if (!result.candidates().isEmpty() || !result.recoveredCandidates().isEmpty()) {
            message.append("\n  candidates = ")
                    .append(result.candidates().size())
                    .append(", recovered = ")
                    .append(result.recoveredCandidates().size());
        }
        return message.toString();
    }
}
