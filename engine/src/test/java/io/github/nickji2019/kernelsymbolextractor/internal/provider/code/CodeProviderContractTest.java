/*
 * Tests the code provider's BTF requirements, rule filtering, and prepared analyzer ownership.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import static io.github.nickji2019.kernelsymbolextractor.testing.CodeSources.bytes;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks code-provider behavior through the production entry points. */
class CodeProviderContractTest {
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

    @Test
    void explicitWithoutImageOffersHiddenSymbolsAndKeepsActualRuleOrder() {
        var offset = CodePatterns.offset("state");
        var rules = new ArrayList<CodeRule>();
        for (String function : List.of("read_state", "get_state")) {
            var pattern = CodePatterns.returnsAll(CodePatterns.scope(function),
                    CodePatterns.globalAddress("init_task"), CodePatterns.load32(offset));
            rules.add(CodeRules.memberOffset("task_struct", "state", offset, pattern));
        }
        var query = FactQuery.memberOffset("task_struct", "state");
        var seen = new LinkedHashSet<FactQuery<?>>();
        var symbols = new KernelEvidenceProvider<String>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }

            @Override public boolean supports(FactQuery<?> candidate, String input) {
                if (candidate instanceof FactQuery.SymbolLookup) seen.add(candidate);
                return false;
            }

            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, String input) {
                throw new AssertionError("No supported symbol");
            }
        };
        var outcome = KernelExtractors.withCodeRules(new CodeRuleSet(rules)).analyzer()
                .analyzePrepared(AnalysisRequest.of(query), List.of(),
                        List.of(new ProviderCall<>(symbols, "external")));
        assertEquals(List.of(
                FactQuery.symbol("read_state", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL),
                FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL),
                FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL),
                FactQuery.symbol("get_state", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)),
                List.copyOf(seen));
        var report = assertInstanceOf(CombinedFactReport.class,
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report());
        assertEquals(List.of(query), report.request().queries());
        var observations = report.result(query).attempts().stream()
                .filter(FactAttempt.FromProvider.class::isInstance)
                .map(FactAttempt.FromProvider.class::cast)
                .flatMap(attempt -> attempt.codeRule().stream()).toList();
        assertEquals(2, observations.size());
        for (int i = 0; i < rules.size(); i++) {
            assertSame(rules.get(i), observations.get(i).rule());
            assertEquals(CodeRuleObservation.Terminal.NO_INPUT, observations.get(i).terminal());
        }
    }

    /** Verifies configured code without an image leaves the BTF candidate incomplete. */
    @Test
    void configuredCodeWithoutImageKeepsBtfCandidateIncomplete() {
        var q = FactQuery.memberOffset("task_struct", "prio");
        var source = TestSources.rawBtf(bytes(prioBtf()), BtfTarget.AARCH64_LE);
        var defaultReport = KernelExtractors.extract(source, q);
        assertTrue(defaultReport.result(q).usable());
        assertTrue(
                defaultReport.attempts().stream()
                        .noneMatch(a -> a.kind() == ProviderKind.ARM64_DISASSEMBLY));
        var report = KernelExtractors.withCodeRules(TaskRules.create()).extract(source, q);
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
        var source = TestSources.rawBtf(bytes(prioBtf()), BtfTarget.AARCH64_LE);
        var report = KernelExtractors.withCodeRules(new CodeRuleSet(List.of())).extract(source, q);
        assertEquals(FactState.UNSUPPORTED, report.result(q).state());
        var other = FactQuery.memberOffset("task_struct", "cred", ProviderKind.ARM64_DISASSEMBLY);
        assertEquals(
                FactState.UNSUPPORTED,
                KernelExtractors.withCodeRules(TaskRules.create())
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
                KernelExtractors.withCodeRules(TaskRules.create())
                        .extract(
                                List.of(
                                        TestSources.arm64Image(bytes(image.array())),
                                        TestSources.systemMap(bytes(symbols))),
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
                            public ByteBuffer readFully(long at, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, (int) at, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Closes the fixture source. */
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        var extractor = KernelExtractors.withCodeRules(TaskRules.create());
        var q = FactQuery.memberOffset("task_struct", "prio");
        try (var owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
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
