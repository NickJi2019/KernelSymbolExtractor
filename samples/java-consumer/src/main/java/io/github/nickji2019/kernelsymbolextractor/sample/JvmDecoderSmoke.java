package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Exercises the JVM artifact's native decoder as an isolated Maven consumer. */
public final class JvmDecoderSmoke {
    private JvmDecoderSmoke() {}

    public static void main(String[] args) {
        verifyPublicCodeQuery();
    }

    private static void verifyPublicCodeQuery() {
        byte[] image = new byte[512];
        ByteBuffer bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putLong(16, image.length);
        bytes.putInt(56, 0x644d5241);
        bytes.putInt(0x100, 0xb9400000 | (5 << 10) | (3 << 5)); // ldr w0, [x3, #20]
        bytes.putInt(0x104, 0xd65f03c0); // ret
        ArtifactSource imageSource = source(image);
        ArtifactSource mapSource = source(("ffff000000000000 T _text\n" +
                "ffff000000000100 T node_length\n").getBytes(StandardCharsets.US_ASCII));
        var rule = CodeRules.memberOffset("node", "length", CodePatterns.returnedLoad(
                "node_length", CodePatterns.argument(3), ScalarWidth.U32));
        var query = FactQuery.memberOffset("node", "length", ProviderKind.ARM64_DISASSEMBLY);
        var report = KernelExtractors.withCodeRules(rule).extract(List.of(
                KernelSource.arm64Image(imageSource), KernelSource.systemMap(mapSource)), query);
        var result = report.result(query);
        if (!result.usable() || result.candidates().size() != 1 ||
                !result.candidates().get(0).value().value().equals(UInt64.fromBits(20)))
            throw new AssertionError("Public Code query failed to derive offset 20: " + result);
        if (result.candidates().get(0).evidence().stream()
                .noneMatch(evidence -> evidence.providerKind() == ProviderKind.ARM64_DISASSEMBLY))
            throw new AssertionError("Public Code query has no ARM64 disassembly evidence");
    }

    private static ArtifactSource source(byte[] contents) {
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return contents.length; }
            @Override public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || offset + length > contents.length) throw new IOException("range");
                return ByteChunk.copyOf(ByteBuffer.wrap(contents, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() {}
        };
    }
}
