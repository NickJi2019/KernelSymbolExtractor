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
        var limited =
                assertInstanceOf(
                        Aarch64Decoder.LiftResult.Unknown.class,
                        decoder.liftWindow(window(0xb9408400), 8192));
        assertEquals(Aarch64Decoder.SemanticUnknown.BUDGET_EXHAUSTED, limited.reason());
    }

    /**
     * Checks unsupported instruction effects remain unsupported instead of falling back to
     * disassembly.
     */
    @Test
    void unsupportedEffectsDoNotFallBackToDisassembly() {
        assertInstanceOf(
                Aarch64Decoder.LiftResult.Unknown.class, open().liftWindow(window(0xc8027c23), 64));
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
