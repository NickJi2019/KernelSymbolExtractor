package io.github.nickji2019.kernelsymbolextractor.android.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CapstoneAndroidLoadTest {
    @Test public void realA301BootCodeStreamCoversSpEl0Reference() throws Exception {
        File image = new File(InstrumentationRegistry.getInstrumentation().getContext()
                .getFilesDir(), "a301-boot.img");
        assertTrue("real A301SO boot fixture is required", image.isFile());
        ArtifactSource source = () -> {
            RandomAccessFile file = new RandomAccessFile(image, "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
        long start = 0x17773f0L;
        long end = 0x1777904L;
        CodeRange range = new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end));
        ArrayList<KernelRecord.CodeWord> words = new ArrayList<>();
        ArrayList<KernelRecord> terminals = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> scanned =
                io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors.scanCode(
                        new CodeInput.AndroidBoot(source, UInt64.fromBits(0)), range, record -> {
                            terminals.add(record);
                            if (record instanceof KernelRecord.CodeWord word) words.add(word);
                        });
        CodeScanSummary summary = assertInstanceOf(ExtractionOutcome.Completed.class,
                scanned).report() instanceof CodeScanSummary value ? value : null;
        assertTrue(summary.rawCoverageComplete());
        assertEquals((end - start) / 4, summary.emittedWords());
        assertEquals(summary.emittedWords(), summary.recognizedWords()
                + summary.otherWords() + summary.undecodedWords());
        assertEquals(SourceState.READY, ((KernelRecord.SourceEnd)
                terminals.get(terminals.size() - 2)).state());
        KernelRecord.CodeWord hit = words.stream().filter(word ->
                word.record().textRelativePc().toBits() == 0x1777430L).findFirst().orElseThrow();
        assertEquals(0xd5384114, hit.record().encodedWordLeBits());
        assertEquals(UInt64.fromBits(0x1777430L), hit.record().imageOffset());
        Aarch64Instruction instruction = assertInstanceOf(CodeWordRecord.Decode.Recognized.class,
                hit.record().decode()).instruction();
        assertEquals(Aarch64Instruction.Mnemonic.MRS, instruction.mnemonic());
        assertEquals(Aarch64Instruction.SystemRegisterName.SP_EL0,
                assertInstanceOf(Aarch64Instruction.SystemRegister.class,
                        instruction.operands().get(1)).name());
    }

    @Test public void projectAuthoredVectorParityAndLifecycle() throws Exception {
        Aarch64Decoder.OpenResult.Ready ready = assertInstanceOf(
                Aarch64Decoder.OpenResult.Ready.class, CapstoneAarch64Decoder.open());
        Aarch64Decoder decoder = ready.decoder();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                InstrumentationRegistry.getInstrumentation().getContext().getAssets()
                        .open("k5d-aarch64-vectors.tsv"), StandardCharsets.UTF_8))) {
            String line;
            int count = 0;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith("#") || line.isBlank()) continue;
                String[] fields = line.split("\t", -1);
                int word = (int) Long.parseUnsignedLong(fields[0], 16);
                long pc = Long.parseUnsignedLong(fields[1], 16);
                Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
                CodeWordRecord projected = CodeDecoderProjection.project(word, pc, pc, step);
                assertEquals(word, projected.encodedWordLeBits());
                assertEquals(pc, projected.textRelativePc().toBits());
                if (fields[2].equals("UNDECODED")) {
                    assertTrue("word=" + fields[0] + " step=" + step,
                            step instanceof Aarch64Decoder.Step.Undecoded);
                    assertTrue(projected.decode() instanceof CodeWordRecord.Decode.Undecoded);
                } else if (fields[2].equals("OTHER")) {
                    assertTrue(projected.decode() instanceof CodeWordRecord.Decode.Other);
                } else {
                    assertTrue("word=" + fields[0] + " step=" + step,
                            step instanceof Aarch64Decoder.Step.Decoded);
                    Aarch64Decoder.Instruction instruction =
                            ((Aarch64Decoder.Step.Decoded) step).instruction();
                    assertEquals(pc, instruction.pcBits());
                    assertEquals(4, instruction.byteLength());
                    assertEquals("word=" + fields[0], fields[2], instruction.mnemonic().name());
                    assertEquals("word=" + fields[0], fields[3], render(instruction.operands()));
                    Aarch64Instruction publicInstruction = ((CodeWordRecord.Decode.Recognized)
                            projected.decode()).instruction();
                    assertEquals(fields[2], publicInstruction.mnemonic().name());
                    assertEquals("word=" + fields[0], fields[3], renderPublic(publicInstruction.operands()));
                }
                count++;
            }
            assertEquals(22, count);
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertEquals(Aarch64Decoder.Failure.CLOSED,
                assertInstanceOf(Aarch64Decoder.Step.Failed.class,
                        decoder.decodeOne(0xd503201f, 0x1000)).failure());
    }

    @Test public void invalidPcOverflowThreadAndInterrupt() throws Exception {
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            assertFailure(decoder.decodeOne(0x94000002, 0x1001), Aarch64Decoder.Failure.INVALID_PC);
            assertFailure(decoder.decodeOne(0x94000002, -4L), Aarch64Decoder.Failure.ADDRESS_OVERFLOW);
            AtomicReference<Aarch64Decoder.Step> otherThread = new AtomicReference<>();
            Thread thread = new Thread(() -> otherThread.set(decoder.decodeOne(0xd503201f, 0x1000)));
            thread.start();
            thread.join();
            assertFailure(otherThread.get(), Aarch64Decoder.Failure.THREAD_VIOLATION);
            Thread.currentThread().interrupt();
            try {
                assertFailure(decoder.decodeOne(0xd503201f, 0x1000), Aarch64Decoder.Failure.DECODE_FAILED);
            } finally {
                Thread.interrupted();
            }
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class, decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            decoder.close();
        }
    }

    @Test public void independentHandlesAndBoundedRepeatedDecode() throws Exception {
        Aarch64Decoder first = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                Aarch64Decoder second = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                        CapstoneAarch64Decoder.open()).decoder();
                try {
                    start.await();
                    for (int i = 0; i < 10_000; i++) {
                        assertInstanceOf(Aarch64Decoder.Step.Decoded.class,
                                second.decodeOne(0x94000002, 0x1000));
                    }
                } finally {
                    assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, second.close());
                }
            } catch (Throwable failure) {
                workerFailure.set(failure);
            }
        });
        worker.start();
        try {
            start.countDown();
            for (int i = 0; i < 10_000; i++) {
                assertInstanceOf(Aarch64Decoder.Step.Decoded.class, first.decodeOne(0xd503201f, 0x1000));
            }
        } finally {
            first.close();
            worker.join();
        }
        assertEquals(null, workerFailure.get());
    }

    @Test public void partialOpenFaultsReleaseNativeResources() {
        for (int i = 0; i < 100; i++) {
            assertEquals(Aarch64Decoder.Failure.OPEN_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(1)).failure());
            assertEquals(Aarch64Decoder.Failure.OPTION_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(2)).failure());
            assertEquals(Aarch64Decoder.Failure.ALLOCATION_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(3)).failure());
        }
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class, decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    @Test public void jniExceptionsRemainTypedAndHandleRemainsUsable() {
        CapstoneAarch64Decoder decoder = (CapstoneAarch64Decoder) assertInstanceOf(
                Aarch64Decoder.OpenResult.Ready.class, CapstoneAarch64Decoder.open()).decoder();
        try {
            assertFailure(decoder.decodeForTest(0xd503201f, 0x1000, 1),
                    Aarch64Decoder.Failure.DECODE_FAILED);
            assertFailure(decoder.decodeForTest(0xd503201f, 0x1000, 2),
                    Aarch64Decoder.Failure.DECODE_FAILED);
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class,
                    decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    private static void assertFailure(Aarch64Decoder.Step step, Aarch64Decoder.Failure expected) {
        assertEquals(expected, assertInstanceOf(Aarch64Decoder.Step.Failed.class, step).failure());
    }

    private static <T> T assertInstanceOf(Class<T> type, Object value) {
        assertTrue("Expected " + type.getSimpleName() + " but got " + value, type.isInstance(value));
        return type.cast(value);
    }

    private static String render(List<Aarch64Decoder.Operand> operands) {
        List<String> values = new ArrayList<>();
        for (Aarch64Decoder.Operand operand : operands) {
            if (operand instanceof Aarch64Decoder.Register register) {
                values.add("R:" + reg(register));
            } else if (operand instanceof Aarch64Decoder.Immediate immediate) {
                values.add("I:" + immediate.value());
            } else if (operand instanceof Aarch64Decoder.PcTarget target) {
                values.add("P:" + Long.toUnsignedString(target.addressBits(), 16));
            } else if (operand instanceof Aarch64Decoder.Memory memory) {
                values.add("M:" + reg(memory.base()) + ":" +
                        (memory.index() == null ? "-" : reg(memory.index())) + ":" +
                        memory.displacement() + ":" + memory.addressing());
                assertEquals(memory.addressing() != Aarch64Decoder.Addressing.OFFSET, memory.writeback());
            } else if (operand instanceof Aarch64Decoder.SystemRegister system) {
                values.add("S:" + system.name());
            } else {
                throw new AssertionError(operand);
            }
        }
        return String.join(",", values);
    }

    private static String reg(Aarch64Decoder.Register register) {
        String name = switch (register.role()) {
            case GENERAL -> (register.width() == Aarch64Decoder.Width.X64 ? "X" : "W") + register.number();
            case STACK_POINTER -> register.width() == Aarch64Decoder.Width.X64 ? "SP" : "WSP";
            case ZERO -> register.width() == Aarch64Decoder.Width.X64 ? "XZR" : "WZR";
        };
        if (register.shift().kind() != Aarch64Decoder.ShiftKind.NONE)
            name += "/" + register.shift().kind() + register.shift().amount();
        if (register.extend().kind() != Aarch64Decoder.ExtendKind.NONE)
            name += "/" + register.extend().kind() + register.extend().amount();
        return name;
    }

    private static String renderPublic(List<Aarch64Instruction.Operand> operands) {
        List<String> values = new ArrayList<>();
        for (Aarch64Instruction.Operand operand : operands) {
            if (operand instanceof Aarch64Instruction.Register register) {
                values.add("R:" + publicReg(register));
            } else if (operand instanceof Aarch64Instruction.Immediate immediate) {
                values.add("I:" + immediate.value());
            } else if (operand instanceof Aarch64Instruction.PcTarget target) {
                values.add("P:" + Long.toUnsignedString(target.address().toBits(), 16));
            } else if (operand instanceof Aarch64Instruction.Memory memory) {
                values.add("M:" + publicReg(memory.base()) + ":" +
                        memory.index().map(CapstoneAndroidLoadTest::publicReg).orElse("-") + ":" +
                        memory.displacement() + ":" + memory.addressing());
                assertEquals(memory.addressing() != Aarch64Instruction.Addressing.OFFSET,
                        memory.writeback());
            } else if (operand instanceof Aarch64Instruction.SystemRegister system) {
                values.add("S:" + system.name());
            } else throw new AssertionError(operand);
        }
        return String.join(",", values);
    }

    private static String publicReg(Aarch64Instruction.Register register) {
        String name = switch (register.role()) {
            case GENERAL -> (register.width() == Aarch64Instruction.Width.X64 ? "X" : "W")
                    + register.number();
            case STACK_POINTER -> register.width() == Aarch64Instruction.Width.X64 ? "SP" : "WSP";
            case ZERO -> register.width() == Aarch64Instruction.Width.X64 ? "XZR" : "WZR";
        };
        if (register.shift().kind() != Aarch64Instruction.ShiftKind.NONE)
            name += "/" + register.shift().kind() + register.shift().amount();
        if (register.extend().kind() != Aarch64Instruction.ExtendKind.NONE)
            name += "/" + register.extend().kind() + register.extend().amount();
        return name;
    }
}
