package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAddressMapping;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberOffsetRule;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.*;
import static org.junit.jupiter.api.Assertions.*;

final class DirectCodeRuleExecutionTest {
    private static Register x(int n) { return Register.plain(n, Width.X64, Role.GENERAL); }
    private static Register w(int n) { return Register.plain(n, Width.W32, Role.GENERAL); }
    private static FixtureDecoderFactory.Word word(long pc, int raw, Mnemonic mnemonic, Operand... operands) {
        return new FixtureDecoderFactory.Word(raw, new Instruction(pc, mnemonic, List.of(operands)));
    }
    private static FixtureDecoderFactory.Word load(long pc, int base, int offset) {
        return word(pc, 0xb9400000 | ((offset / 4) << 10) | (base << 5), Mnemonic.LDR,
                w(0), new Memory(x(base), null, offset, Addressing.OFFSET, false));
    }
    private static FixtureDecoderFactory.Word ret(long pc) { return word(pc, 0xd65f03c0, Mnemonic.RET, x(30)); }
    private static MemberOffsetRule returned(int argument) {
        return CodeRules.memberOffset("node", "length", CodePatterns.returnedLoad("node_length",
                CodePatterns.argument(argument), ScalarWidth.U32));
    }

    @Test void publicReturnedLoadUsesDeclaredArgumentAndMaterializesRawTypedEvidence() {
        for (int argument : List.of(0, 3)) for (int offset : List.of(20, 44)) {
            var rule = returned(argument);
            var run = execute(Map.of(0x100L, load(0x100, argument, offset), 0x104L, ret(0x104)), rule, null);
            assertTrue(run.result().usable(), run.result().toString());
            assertEquals(offset, run.result().candidates().get(0).value().value().toBits());
            var evidence = run.result().candidates().get(0).evidence().stream()
                    .filter(e -> e.providerKind() == ProviderKind.ARM64_DISASSEMBLY).findFirst().orElseThrow();
            var observation = assertInstanceOf(CandidateEvidence.class, evidence).codeRule().orElseThrow();
            assertEquals(rule, observation.rule());
            assertFalse(observation.builtin());
            assertInstanceOf(CodeAddressMapping.LinuxImage.class, observation.mapping().orElseThrow());
            assertTrue(observation.instructions().stream().allMatch(observation.mapping().orElseThrow()::maps));
            assertEquals(CodeRuleObservation.Terminal.MATCH, observation.terminal());
            assertEquals(List.of(0x100L, 0x104L), observation.instructions().stream()
                    .map(record -> record.textRelativePc().toBits()).toList());
            assertEquals(load(0x100, argument, offset).raw(), observation.instructions().get(0).encodedWordLeBits());
            assertTrue(observation.instructions().stream().allMatch(record -> record.decode() instanceof CodeWordRecord.Decode.Recognized));
        }
    }

    @Test void publicCallArgumentAddressUsesDeclaredBaseAndCalleeArgument() {
        var rule = CodeRules.memberOffset("node", "length", CodePatterns.callArgumentAddress(
                "node_length", CodePatterns.argument(3), "consume", 1));
        int offset = 76;
        var run = execute(Map.of(
                0x100L, word(0x100, 0x91000061 | (offset << 10), Mnemonic.ADD, x(1), x(3), new Immediate(offset)),
                0x104L, word(0x104, 0x9400001f, Mnemonic.BL, new PcTarget(0x180)),
                0x108L, ret(0x108)), rule, null);
        assertTrue(run.result().usable(), run.result().toString());
        assertEquals(offset, run.result().candidates().get(0).value().value().toBits());
    }

    @Test void btfSuccessDoesNotShortCircuitCodeAndDifferentValuesRemainConflict() {
        for (int codeOffset : List.of(20, 44)) {
            var run = execute(Map.of(0x100L, load(0x100, 3, codeOffset), 0x104L, ret(0x104)), returned(3), 20);
            if (codeOffset == 20) {
                assertTrue(run.result().usable(), run.result().toString());
                assertEquals(Set.of(ProviderKind.BTF, ProviderKind.ARM64_DISASSEMBLY),
                        new HashSet<>(run.result().candidates().get(0).evidence().stream().map(FactEvidence::providerKind).toList()));
            } else {
                assertEquals(FactState.CONFLICT, run.result().state());
                assertEquals(2, run.result().candidates().size());
                assertFalse(run.result().usable());
            }
        }
    }

    @Test void knownConstantReturnAndUnknownInstructionCannotProduceCandidate() {
        var constant = execute(Map.of(0x100L, word(0x100, 0x52800000, Mnemonic.MOVZ,
                w(0), new MoveWideImmediate(0, 0)), 0x104L, ret(0x104)), returned(3), null);
        assertTrue(constant.result().candidates().isEmpty());
        assertTrue(constant.result().complete(), constant.result().toString());
        var unknown = execute(Map.of(0x100L, word(0x100, 0, Mnemonic.OTHER), 0x104L, ret(0x104)), returned(3), null);
        assertTrue(unknown.result().candidates().isEmpty());
        assertFalse(unknown.result().complete());
    }

    @Test void rawNopCannotMasqueradeAsAliasMoveOrReturn() {
        var alias = execute(Map.of(
                0x100L, word(0x100, 0xd503201f, Mnemonic.MOV, x(2), x(3)),
                0x104L, load(0x104, 2, 20), 0x108L, ret(0x108)), returned(3), null);
        assertFalse(alias.result().usable(), alias.result().toString());
        assertFalse(alias.result().complete());
        var falseReturn = execute(Map.of(0x100L, load(0x100, 3, 20),
                0x104L, word(0x104, 0xd503201f, Mnemonic.RET, x(30))), returned(3), null);
        assertFalse(falseReturn.result().usable(), falseReturn.result().toString());
        assertFalse(falseReturn.result().complete());
    }

    @Test void truncatedDisplayFrontiersCannotHideLaterUnknownPath() {
        Map<Long, FixtureDecoderFactory.Word> words = new LinkedHashMap<>();
        // Keep the entry object in a callee-saved register across 33 unrelated calls.
        // The target address is proved before a branch outside the actual Image. The old
        // capped display list contained only MAY_RETURN and hid that structural frontier.
        words.put(0x100L, word(0x100, 0xaa0303f3, Mnemonic.MOV, x(19), x(3)));
        for (int index = 0; index < 33; index++) {
            long pc = 0x104L + index * 4;
            int raw = 0x94000000 | (int) ((0x1c0 - pc) / 4 & 0x3ffffff);
            words.put(pc, word(pc, raw, Mnemonic.BL, new PcTarget(0x1c0)));
        }
        words.put(0x188L, word(0x188, 0x91013261, Mnemonic.ADD, x(1), x(19), new Immediate(76)));
        words.put(0x18cL, word(0x18c, 0x97fffffd, Mnemonic.BL, new PcTarget(0x180)));
        words.put(0x190L, word(0x190, 0x1400039c, Mnemonic.B, new PcTarget(0x1000)));
        var rule = CodeRules.memberOffset("node", "length", CodePatterns.callArgumentAddress(
                "node_length", CodePatterns.argument(3), "consume", 1));
        var run = execute(words, rule, null);
        assertEquals(76, run.result().candidates().get(0).value().value().toBits());
        assertFalse(run.result().complete());
        assertFalse(run.result().usable());
    }

    @Test void decoderFatalSurvivesOrdinaryCleanupFailure() {
        InternalError fatal = new InternalError("fixture fatal decode");
        FixtureDecoderFactory.DECODE_FATAL.set(fatal);
        FixtureDecoderFactory.CLOSE_FAILED.set(true);
        try {
            var actual = assertThrows(InternalError.class, () -> execute(Map.of(
                    0x100L, load(0x100, 3, 20), 0x104L, ret(0x104)), returned(3), null));
            assertSame(fatal, actual);
            assertTrue(Arrays.stream(actual.getSuppressed()).anyMatch(error -> error instanceof CodeRuleCoordinator.CleanupFailure));
        } finally {
            FixtureDecoderFactory.DECODE_FATAL.remove();
            FixtureDecoderFactory.CLOSE_FAILED.remove();
        }
    }

    private record Run(FactResult<FactValue.OffsetValue> result) {}
    private static Run execute(Map<Long, FixtureDecoderFactory.Word> words, MemberOffsetRule rule, Integer btfOffset) {
        byte[] image = new byte[512];
        var bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putLong(16, image.length); bytes.putInt(56, 0x644d5241);
        words.forEach((pc, value) -> bytes.putInt(pc.intValue(), value.raw()));
        AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();
        AtomicInteger sourceCloses = new AtomicInteger();
        var sources = new ArrayList<KernelSource>();
        sources.add(KernelSource.arm64Image(source(image, sourceCloses)));
        sources.add(KernelSource.systemMap(source(("ffff000000000000 T _text\n"
                + "ffff000000000100 T node_length\nffff000000000180 T consume\n").getBytes(StandardCharsets.US_ASCII), sourceCloses)));
        if (btfOffset != null) sources.add(KernelSource.rawBtf(source(btf(btfOffset), sourceCloses), BtfTarget.AARCH64_LE));
        var query = btfOffset == null ? FactQuery.memberOffset("node", "length", ProviderKind.ARM64_DISASSEMBLY)
                : FactQuery.memberOffset("node", "length");
        assertNull(FixtureDecoderFactory.CURRENT.get());
        FixtureDecoderFactory.CURRENT.set(new FixtureDecoderFactory.Fixture(Map.copyOf(words), opens, closes));
        try {
            var report = KernelExtractors.withCodeRules(rule).extract(sources, query);
            assertEquals(sources.size(), sourceCloses.get());
            assertTrue(opens.get() > 0, "rule must actually open the configured test decoder");
            assertEquals(opens.get(), closes.get());
            return new Run(report.result(query));
        } finally { FixtureDecoderFactory.CURRENT.remove(); }
    }
    private static ArtifactSource source(byte[] bytes, AtomicInteger closes) {
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
    }
    private static byte[] btf(int offset) {
        byte[] strings = new byte[] {0,'i','n','t',0,'n','o','d','e',0,'l','e','n','g','t','h',0};
        var out = ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short)0xeb9f).put((byte)1).put((byte)0).putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        out.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        out.putInt(5).putInt((4 << 24) | 1).putInt(offset + 4);
        out.putInt(10).putInt(1).putInt(offset * 8).put(strings);
        return out.array();
    }
}
