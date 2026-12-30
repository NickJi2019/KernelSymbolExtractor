/*
 * Demonstrates looking up a symbol from an in-memory artifact snapshot.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Provides the first-symbol example's source snapshot and lookup entry points. */
public class FirstSymbol {
    /** Creates a read-only artifact source over the supplied byte snapshot. */
    public static ByteBuffer snapshot(byte[] input) {
        return ByteBuffer.wrap(input.clone()).asReadOnlyBuffer();
    }

    /** Looks up a symbol by name and returns a display string for its address or failure. */
    public static String lookup(ByteBuffer source, String name) {
        return lookup(KernelSource.systemMap(source), name);
    }

    /** Uses the same result formatting for a caller-selected memory or file source. */
    public static String lookup(KernelSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(source, query);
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
