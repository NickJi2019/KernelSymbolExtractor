package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.nickji2019.kernelsymbolextractor.internal.bridge.InstructionSemantics.Kind.*;

class SleighAdapterTest {
    private final List<Aarch64Decoder> owners = new ArrayList<>();
    @BeforeEach void reset() {
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.NONE;
        FaultInjectingSleighFactory.opens.set(0); FaultInjectingSleighFactory.closes.set(0); FaultInjectingSleighFactory.lifts.set(0);
    }
    @AfterEach void close() {
        Thread.interrupted(); FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.NONE;
        for(var decoder:owners) assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class,decoder.close());
        assertEquals(0,FaultInjectingSleighFactory.liveNative());
        assertEquals(FaultInjectingSleighFactory.opens.get(),FaultInjectingSleighFactory.closes.get());
    }
    private Aarch64Decoder open() {
        var ready=assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,new FaultInjectingSleighFactory().open());
        owners.add(ready.decoder());return ready.decoder();
    }
    private static List<Integer> window(int first) { return List.of(first,0xd503201f,0xd503201f,0xd503201f); }
    private InstructionSemantics lift(int word) {
        return assertInstanceOf(Aarch64Decoder.LiftResult.Lifted.class,open().liftWindow(window(word),64)).semantics();
    }
    @Test void prioInstructionsLiftToNeutralEffects() {
        assertTrue(lift(0xb9408400).operations().stream().anyMatch(o->o.kind()==LOAD));
        assertTrue(lift(0x51019000).operations().stream().anyMatch(o->o.kind()==SUBTRACT));
        assertTrue(lift(0xd65f03c0).operations().stream().anyMatch(o->o.kind()==RETURN));
    }
    @Test void packedPidTgidUsesSystemRootAndExplicitWidths() {
        assertTrue(lift(0xd5384108).operations().stream().flatMap(o->o.inputs().stream())
                .anyMatch(n->n.space()==InstructionSemantics.Space.REGISTER && n.id()==37));
        assertTrue(lift(0xb9861908).operations().stream().anyMatch(o->o.kind()==SIGN_EXTEND));
        assertTrue(lift(0xb9461d09).operations().stream().anyMatch(o->o.kind()==ZERO_EXTEND));
        var packed=lift(0xaa098100).operations();
        assertTrue(packed.stream().anyMatch(o->o.kind()==SHIFT_LEFT));
        assertTrue(packed.stream().anyMatch(o->o.kind()==BIT_OR));
        assertTrue(lift(0xb40000a8).operations().stream().anyMatch(o->o.kind()==CONDITIONAL_BRANCH));
    }
    @Test void originalMarkersRemainExactFixedLanguageZeroEffects() {
        for(int word:new int[]{0xd503245f,0xd503233f,0xd50323bf}) assertTrue(lift(word).operations().isEmpty());
    }
    @Test void addFlagsAreExplicitlyUnknownOutputsNotIgnored() {
        assertTrue(lift(0x91004000).operations().stream().anyMatch(o->o.kind()==OPAQUE_BOOLEAN));
    }
    @Test void samePcWindowCannotChangeButContextsAreIndependent() {
        var first=open();
        assertInstanceOf(Aarch64Decoder.LiftResult.Lifted.class,first.liftWindow(window(0xb9408400),64));
        assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,first.liftWindow(window(0x51019000),64));
        assertInstanceOf(Aarch64Decoder.LiftResult.Lifted.class,open().liftWindow(window(0x51019000),64));
    }
    @Test void inputShapeAndNativeOpBudgetAreBounded() {
        var decoder=(FaultInjectingSleighFactory.Decoder)open();
        assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,decoder.liftWindow(List.of(1),64));
        var limited=assertInstanceOf(Aarch64Decoder.LiftResult.Unknown.class,decoder.lift(window(0xb9408400),64,0));
        assertEquals(Aarch64Decoder.SemanticUnknown.BUDGET_EXHAUSTED,limited.reason());
    }
    @Test void unsupportedEffectsDoNotFallBackToDisassembly() {
        assertInstanceOf(Aarch64Decoder.LiftResult.Unknown.class,open().liftWindow(window(0xc8027c23),64));
    }
    @Test void openVersionAndJavaHandoffFailuresReleaseOwners() {
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.OPEN;
        assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,new FaultInjectingSleighFactory().open());
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.VERSION;
        assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,new FaultInjectingSleighFactory().open());
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.HANDOFF;
        assertSame(FaultInjectingSleighFactory.HANDOFF_ERROR,assertThrows(InternalError.class,()->new FaultInjectingSleighFactory().open()));
    }
    @Test void translateFailurePoisonsDecoderAndCloseIsIdempotent() {
        var decoder=open(); FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.TRANSLATE;
        assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,decoder.liftWindow(window(0xb9408400),64));
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.NONE;
        assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,decoder.liftWindow(window(0xb9408400),68));
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class,decoder.close());
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class,decoder.close());
        assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,decoder.liftWindow(window(0xb9408400),64));
    }
    @Test void wrongThreadCannotUseOrCloseOwner() throws Exception {
        var decoder=open(); var result=new AtomicReference<Aarch64Decoder.CloseResult>();
        Thread thread=new Thread(()->result.set(decoder.close()));thread.start();thread.join();
        assertEquals(Aarch64Decoder.Failure.THREAD_VIOLATION,
                assertInstanceOf(Aarch64Decoder.CloseResult.Failed.class,result.get()).failure());
        assertEquals(1,FaultInjectingSleighFactory.liveNative());
    }
    @Test void interruptAndCleanupFaultsRemainObservableWithoutLeaks() {
        var decoder=open();FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.INTERRUPT;
        decoder.liftWindow(window(0xb9408400),64);assertTrue(Thread.currentThread().isInterrupted());Thread.interrupted();
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.CLOSE;
        assertInstanceOf(Aarch64Decoder.CloseResult.Failed.class,decoder.close());assertEquals(0,FaultInjectingSleighFactory.liveNative());
    }
    @Test void preexistingInterruptIsPreservedThroughSynchronousAdapterAndClose() {
        Thread.currentThread().interrupt();
        var decoder=open();
        decoder.liftWindow(window(0xb9408400),64);
        decoder.close();
        assertTrue(Thread.currentThread().isInterrupted());
        assertEquals(0,FaultInjectingSleighFactory.liveNative());
    }
    @Test void malformedWireIsRejectedCompletely() {
        assertEquals(Aarch64Decoder.Failure.ALLOCATION_FAILED,
                assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,
                        FaultInjectingSleighFactory.parse(new long[]{3,5,0,0},64,0)).failure());
        for(long[] wire:List.of(new long[]{2,0,4,0},new long[]{3,0,4,0,99},new long[]{3,0,4,257},
                new long[]{3,99,0,0},new long[]{3,0,4,1,1,2,0,Long.MAX_VALUE,8,1,1,0,0,8},
                new long[]{3,0,4,1,15,0,0,0,0,1,1,64,0,8}))
            assertInstanceOf(Aarch64Decoder.LiftResult.Failed.class,FaultInjectingSleighFactory.parse(wire,64,0));
    }
}
