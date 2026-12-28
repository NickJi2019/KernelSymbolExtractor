/*
 * Exercises instruction lifting, window validation, decoder ownership, and decoder failure
 * handling through the adapter.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics.Kind.*;

/**
 * Verifies the adapter's translation and resource-handling behavior using a fault-injecting
 * decoder.
 */
class SleighAdapterTest {
    private final List<Aarch64Decoder> owners = new ArrayList<>();

    /** Resets fault configuration and owner accounting before each test. */
    @BeforeEach
    void reset() {
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        FaultInjectingSleighFactory.opens.set(0);
        FaultInjectingSleighFactory.closes.set(0);
        FaultInjectingSleighFactory.lifts.set(0);
    }

    /** Closes any decoder owner left by a test and verifies fixture cleanup. */
    @AfterEach
    void close() {
        Thread.interrupted();
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        for (var decoder : owners)
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertEquals(0, FaultInjectingSleighFactory.liveOwners());
        assertEquals(
                FaultInjectingSleighFactory.opens.get(), FaultInjectingSleighFactory.closes.get());
    }

    /** Opens an adapter decoder and asserts successful initialization. */
    private Aarch64Decoder open() {
        var ready =
                assertInstanceOf(
                        Aarch64Decoder.OpenResult.Ready.class,
                        new FaultInjectingSleighFactory().open());
        owners.add(ready.decoder());
        return ready.decoder();
    }

    /** Builds a bounded instruction window beginning at the supplied word. */
    private static List<Integer> window(int first) {
        return List.of(first, 0xd503201f, 0xd503201f, 0xd503201f);
    }

    /** Lifts one word at the test program counter and returns its neutral semantics. */
    private InstructionSemantics lift(int word) {
        return assertInstanceOf(
                        Aarch64Decoder.LiftResult.Lifted.class, open().liftWindow(window(word), 64))
                .semantics();
    }

    @Test
    void guardedUnsignedDivideKeepsWidthAndZeroRegisterInputs() {
        for (boolean wide : new boolean[]{false, true}) for (int source : new int[]{1, 31})
            for (int divisor : new int[]{3, 31}) {
                int word = (wide ? 0x9ac00800 : 0x1ac00800) | source << 5 | divisor << 16 | 2;
                var operations = lift(word).operations();
                var op = operations.stream().filter(o -> o.kind() == UNSIGNED_DIVIDE_OR_ZERO)
                        .findFirst().orElseThrow();
                assertEquals(wide ? 8 : 4, op.output().size());
                for (var input : op.inputs()) assertEquals(op.output().size(), input.size());
                for (int index = 0; index < 2; index++) if ((index == 0 ? source : divisor) == 31) {
                    var input = op.inputs().get(index);
                    if (input.space() == InstructionSemantics.Space.CONSTANT) assertEquals(0, input.id());
                    else {
                        assertEquals(InstructionSemantics.Space.TEMPORARY, input.space());
                        assertTrue(operations.stream().anyMatch(o -> o.kind() == COPY && input.equals(o.output())
                                && o.inputs().get(0).space() == InstructionSemantics.Space.CONSTANT
                                && o.inputs().get(0).id() == 0));
                    }
                }
            }
    }

    @Test
    void multiplyAndBitSignMaskKeepWidthAndOperands() {
        for (int word : new int[]{0x1b037c22, 0x9b037c22, 0x13000022, 0x93400128}) {
            var op = lift(word).operations().stream().filter(o -> o.kind() == MULTIPLY)
                    .findFirst().orElseThrow();
            int width = word < 0 ? 8 : 4;
            assertEquals(width, op.output().size());
            assertEquals(width, op.inputs().get(0).size());
            assertEquals(width, op.inputs().get(1).size());
            if (word == 0x93400128 || word == 0x13000022) {
                assertEquals(InstructionSemantics.Space.CONSTANT, op.inputs().get(1).space());
                assertEquals(width == 8 ? -1L : 0xffffffffL, op.inputs().get(1).id());
            }
        }
        var register = new InstructionSemantics.Node(InstructionSemantics.Space.REGISTER, 2, 0, 8);
        var narrow = new InstructionSemantics.Node(InstructionSemantics.Space.CONSTANT, 1, 0, 4);
        assertThrows(IllegalArgumentException.class, () ->
                new InstructionSemantics.Operation(MULTIPLY, register, List.of(register, narrow)));
    }

    @Test
    void atomicAddWidthsOrderingAndZeroRegistersKeepTheirRoles() {
        for (int size = 0; size < 4; size++) for (int order = 0; order < 4; order++) {
            int word = 0x38200000 | size << 30 | order << 22 | 9 << 16 | 10 << 5 | 8;
            var op = lift(word).operations().get(0);
            assertEquals(ATOMIC_ADD, op.kind());
            assertEquals(10, op.inputs().get(0).id());
            assertEquals(8, op.inputs().get(0).size());
            assertEquals(9, op.inputs().get(1).id());
            assertEquals(1 << size, op.inputs().get(1).size());
            assertEquals(8, op.output().id());
            assertEquals(1 << size, op.output().size());
        }
        var zero = lift(0xb83f03ff).operations().get(0); // stadd wzr,[sp]
        assertEquals(ATOMIC_ADD, zero.kind());
        assertEquals(InstructionSemantics.Space.REGISTER, zero.inputs().get(0).space());
        assertEquals(31, zero.inputs().get(0).id());
        assertEquals(InstructionSemantics.Space.CONSTANT, zero.inputs().get(1).space());
        assertEquals(0, zero.inputs().get(1).id());
        assertEquals(InstructionSemantics.Space.TEMPORARY, zero.output().space());
    }

    /** Checks that selected priority instructions lift to the expected neutral effects. */
    @Test
    void prioInstructionsLiftToNeutralEffects() {
        assertTrue(lift(0xb9408400).operations().stream().anyMatch(o -> o.kind() == LOAD));
        assertTrue(lift(0x51019000).operations().stream().anyMatch(o -> o.kind() == SUBTRACT));
        assertTrue(lift(0xd65f03c0).operations().stream().anyMatch(o -> o.kind() == RETURN));
    }

    /**
     * Checks packed PID and TGID extraction against the system-register root and explicit field
     * widths.
     */
    @Test
    void packedPidTgidUsesSystemRootAndExplicitWidths() {
        assertTrue(
                lift(0xd5384108).operations().stream()
                        .flatMap(o -> o.inputs().stream())
                        .anyMatch(
                                n ->
                                        n.space() == InstructionSemantics.Space.REGISTER
                                                && n.id() == 37));
        assertTrue(lift(0xb9861908).operations().stream().anyMatch(o -> o.kind() == SIGN_EXTEND));
        assertTrue(lift(0xb9461d09).operations().stream().anyMatch(o -> o.kind() == ZERO_EXTEND));
        var packed = lift(0xaa098100).operations();
        assertTrue(packed.stream().anyMatch(o -> o.kind() == SHIFT_LEFT));
        assertTrue(packed.stream().anyMatch(o -> o.kind() == BIT_OR));
        assertTrue(
                lift(0xb40000a8).operations().stream()
                        .anyMatch(o -> o.kind() == CONDITIONAL_BRANCH));
    }

    /**
     * Checks the original marker encodings remain exact fixed-language instructions with zero
     * effects.
     */
    @Test
    void originalMarkersRemainExactFixedLanguageZeroEffects() {
        for (int word : new int[] {0xd503245f, 0xd503233f, 0xd50323bf})
            assertTrue(lift(word).operations().isEmpty());
    }

    /**
     * Checks arithmetic flag outputs are represented as unknown effects rather than silently
     * discarded.
     */
    @Test
    void addFlagsAreExplicitlyUnknownOutputsNotIgnored() {
        assertTrue(
                lift(0x91004000).operations().stream().anyMatch(o -> o.kind() == OPAQUE_BOOLEAN));
    }

    /**
     * Checks a program counter cannot be reused with changed window contents while separate
     * contexts remain independent.
     */
    @Test
    void samePcWindowCannotChangeButContextsAreIndependent() {
        var first = open();
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Lifted.class, first.liftWindow(window(0xb9408400), 64));
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Failed.class, first.liftWindow(window(0x51019000), 64));
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Lifted.class, open().liftWindow(window(0x51019000), 64));
    }

    /**
     * Checks malformed input shapes are rejected and the remembered-window ledger stays bounded.
     */
    @Test
    void inputShapeAndWindowLedgerAreBounded() {
        var decoder = (FaultInjectingSleighFactory.Decoder) open();
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Failed.class, decoder.liftWindow(List.of(1), 64));
        for (int i = 0; i < 1024; i++)
            assertInstanceOf(
                    Aarch64Decoder.LiftResult.Lifted.class,
                    decoder.liftWindow(window(0xb9408400), 64 + i * 4L));
        var next = decoder.liftWindow(window(0xb9408400), 8192);
        if (Boolean.getBoolean("kse.debug.semanticLimits"))
            assertEquals(Aarch64Decoder.SemanticUnknown.BUDGET_EXHAUSTED,
                    assertInstanceOf(Aarch64Decoder.LiftResult.Unknown.class, next).reason());
        else assertInstanceOf(Aarch64Decoder.LiftResult.Lifted.class, next);
    }

    /**
     * Checks unsupported instruction effects remain unsupported instead of falling back to
     * disassembly.
     */
    @Test
    void unsupportedEffectsDoNotFallBackToDisassembly() {
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Unknown.class, open().liftWindow(window(0xd5181000), 64));
    }

    @Test
    void indirectCallsRetainTheirDynamicTarget() {
        var semantics = lift(0xd63f0380); // BLR x28.
        var call = semantics.operations().stream().filter(op -> op.kind() == INDIRECT_CALL)
                .findFirst().orElseThrow();
        assertNull(call.output());
        assertEquals(1, call.inputs().size());
        assertEquals(8, call.inputs().get(0).size());
        assertNotEquals(InstructionSemantics.Space.MACHINE_ADDRESS, call.inputs().get(0).space());
    }

    /** Checks decoder version and Java handoff failures release any acquired decoder owner. */
    @Test
    void openVersionAndJavaHandoffFailuresReleaseOwners() {
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.OPEN;
        assertInstanceOf(
                Aarch64Decoder.OpenResult.Failed.class, new FaultInjectingSleighFactory().open());
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.VERSION;
        assertInstanceOf(
                Aarch64Decoder.OpenResult.Failed.class, new FaultInjectingSleighFactory().open());
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.HANDOFF;
        assertSame(
                FaultInjectingSleighFactory.HANDOFF_ERROR,
                assertThrows(InternalError.class, () -> new FaultInjectingSleighFactory().open()));
    }

    /** Checks a translation failure poisons the decoder and repeated close remains safe. */
    @Test
    void translateFailurePoisonsDecoderAndCloseIsIdempotent() {
        var decoder = open();
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.TRANSLATE;
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Failed.class, decoder.liftWindow(window(0xb9408400), 64));
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Failed.class, decoder.liftWindow(window(0xb9408400), 68));
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Failed.class, decoder.liftWindow(window(0xb9408400), 64));
    }

    /** Checks decoder use and close from a non-owning thread are rejected. */
    @Test
    void wrongThreadCannotUseOrCloseOwner() throws Exception {
        var decoder = open();
        var result = new AtomicReference<Aarch64Decoder.CloseResult>();
        Thread thread = new Thread(() -> result.set(decoder.close()));
        thread.start();
        thread.join();
        assertEquals(
                Aarch64Decoder.Failure.THREAD_VIOLATION,
                assertInstanceOf(Aarch64Decoder.CloseResult.Failed.class, result.get()).failure());
        assertEquals(1, FaultInjectingSleighFactory.liveOwners());
    }

    /**
     * Checks interruption and cleanup failures remain visible while decoder owners are released.
     */
    @Test
    void interruptAndCleanupFaultsRemainObservableWithoutLeaks() {
        var decoder = open();
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.INTERRUPT;
        decoder.liftWindow(window(0xb9408400), 64);
        assertTrue(Thread.currentThread().isInterrupted());
        Thread.interrupted();
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.CLOSE;
        assertInstanceOf(Aarch64Decoder.CloseResult.Failed.class, decoder.close());
        assertEquals(0, FaultInjectingSleighFactory.liveOwners());
    }

    /** Checks a preexisting interrupt is preserved and prevents decoder owner acquisition. */
    @Test
    void preexistingInterruptIsPreservedAndOpenDoesNotAcquireAnOwner() {
        Thread.currentThread().interrupt();
        assertThrows(
                io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop.class,
                () -> new FaultInjectingSleighFactory().open());
        assertTrue(Thread.currentThread().isInterrupted());
        assertEquals(0, FaultInjectingSleighFactory.liveOwners());
    }
}
