/*
 * Tests the code provider's BTF requirements, rule filtering, and prepared analyzer ownership.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks code-provider behavior through the production entry points. */
class CodeProviderContractTest {
    static ArtifactSource bytes(byte[] data) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the fixture source's byte length. */
                    public long size() {
                        return data.length;
                    }

                    /** Reads a range from the fixture source. */
                    public ByteChunk readFully(long at, int length) {
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(data, Math.toIntExact(at), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Closes the fixture source. */
                    public void close() {}
                };
    }

    /** Creates the PRIO BTF fixture used by code-provider tests. */
    static byte[] prioBtf() {
        byte[] strings = "\0int\0task_struct\0prio\0".getBytes(StandardCharsets.US_ASCII);
        var b = ByteBuffer.allocate(64 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0xeb9f)
                .put((byte) 1)
                .put((byte) 0)
                .putInt(24)
                .putInt(0)
                .putInt(40)
                .putInt(40)
                .putInt(strings.length);
        b.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        b.putInt(5).putInt((4 << 24) | 1).putInt(256).putInt(17).putInt(1).putInt(132 * 8);
        b.put(strings);
        return b.array();
    }

    /** Verifies configured code without an image leaves the BTF candidate incomplete. */
    @Test
    void configuredCodeWithoutImageKeepsBtfCandidateIncomplete() {
        var q = FactQuery.memberOffset("task_struct", "prio");
        var source = KernelSource.rawBtf(bytes(prioBtf()), BtfTarget.AARCH64_LE);
        var defaultReport = KernelExtractors.extract(source, q);
        assertTrue(defaultReport.result(q).usable());
        assertTrue(
                defaultReport.attempts().stream()
                        .noneMatch(a -> a.kind() == ProviderKind.ARM64_DISASSEMBLY));
        var report = KernelExtractors.withCodeRules(CodeRules.builtin()).extract(source, q);
        assertEquals(132, report.result(q).candidates().get(0).value().value().toBits());
        assertFalse(report.result(q).complete());
        assertFalse(report.result(q).usable());
        assertFalse(
                CombinedFactReport.merge(report.request(), report.producer(), List.of(report))
                        .result(q)
                        .complete());
    }

    /** Verifies empty configuration and nonmatching rules trigger no code analysis. */
    @Test
    void emptyConfigurationAndNonMatchingRuleHaveNoCodeWork() {
        var q = FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
        var source = KernelSource.rawBtf(bytes(prioBtf()), BtfTarget.AARCH64_LE);
        var report = KernelExtractors.withCodeRules(new CodeRuleSet(List.of())).extract(source, q);
        assertEquals(FactState.UNSUPPORTED, report.result(q).state());
        var other = FactQuery.memberOffset("task_struct", "cred", ProviderKind.ARM64_DISASSEMBLY);
        assertEquals(
                FactState.UNSUPPORTED,
                KernelExtractors.withCodeRules(CodeRules.builtin())
                        .extract(source, other)
                        .result(other)
                        .state());
    }

    /** Verifies the production backend produces PRIO facts through the public entry point. */
    @Test
    void productionBackendProducesPrioThroughThePublicEntry() {
        var image = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 512)
                .putInt(56, 0x644d5241)
                .putInt(256, 0xb9408400)
                .putInt(260, 0x51019000)
                .putInt(264, 0xd65f03c0);
        var symbols =
                "ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                        .getBytes(StandardCharsets.US_ASCII);
        var q = FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
        var result =
                KernelExtractors.withCodeRules(CodeRules.builtin())
                        .extract(
                                List.of(
                                        KernelSource.arm64Image(bytes(image.array())),
                                        KernelSource.systemMap(bytes(symbols))),
                                q)
                        .result(q);
        assertTrue(result.complete(), result.toString());
        assertEquals(132, result.candidates().get(0).value().value().toBits());
    }

    /** Verifies a configured prepared analyzer borrows its owner and can be reused. */
    @Test
    void configuredPreparedAnalyzerBorrowsOwnerAndCanBeReused() throws Exception {
        var closes = new AtomicInteger();
        var data = prioBtf();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the fixture source's byte length. */
                            public long size() {
                                return data.length;
                            }

                            /** Reads a range from the fixture source. */
                            public ByteChunk readFully(long at, int length) {
                                return ByteChunk.copyOf(
                                        ByteBuffer.wrap(data, (int) at, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Closes the fixture source. */
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        var extractor = KernelExtractors.withCodeRules(CodeRules.builtin());
        var q = FactQuery.memberOffset("task_struct", "prio");
        try (var owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        KernelSource.rawBtf(source, BtfTarget.AARCH64_LE)))
                        .resources()) {
            for (int i = 0; i < 2; i++)
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        extractor
                                .analyzer()
                                .analyzePrepared(AnalysisRequest.of(q), owner.resources()));
            assertEquals(0, closes.get());
        }
        assertEquals(1, closes.get());
    }
}
