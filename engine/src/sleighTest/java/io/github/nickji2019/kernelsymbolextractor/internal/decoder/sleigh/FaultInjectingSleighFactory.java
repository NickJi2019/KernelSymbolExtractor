/*
 * Provides deterministic decoder faults for tests of Sleigh adapter error handling and owner
 * cleanup.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.Aarch64Decoder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only decorator: all successful work uses the production Java adapter. */
public final class FaultInjectingSleighFactory implements Aarch64Decoder.Factory {
    static final AtomicInteger opens = new AtomicInteger(),
            closes = new AtomicInteger(),
            lifts = new AtomicInteger();

    /** Selects which decoder operation the fixture should fail. */
    enum Fault {
        NONE,
        OPEN,
        TRANSLATE,
        CLOSE,
        INTERRUPT,
        VERSION,
        HANDOFF
    }

    static Fault fault = Fault.NONE;
    static java.util.function.LongConsumer observeLift;
    static long failAtPc = Long.MIN_VALUE;
    static long interruptAtPc = Long.MIN_VALUE;
    static final InternalError HANDOFF_ERROR = new InternalError("test decorator owner handoff");

    /** Returns the number of decoder owners currently retained by the fault-injecting fixture. */
    static int liveOwners() {
        return opens.get() - closes.get();
    }

    /**
     * Opens a decoder fixture, returning the configured open failure or a tracked decoder owner.
     */
    @Override
    public Aarch64Decoder.OpenResult open() {
        if (fault == Fault.OPEN)
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED);
        if (fault == Fault.VERSION)
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.VERSION_MISMATCH);
        var result = new SleighDecoderFactory().open();
        if (!(result instanceof Aarch64Decoder.OpenResult.Ready ready)) return result;
        opens.incrementAndGet();
        boolean transferred = false;
        try {
            if (fault == Fault.HANDOFF) throw HANDOFF_ERROR;
            var wrapped =
                    new Aarch64Decoder.OpenResult.Ready(
                            new Decoder((SleighDecoderFactory.Decoder) ready.decoder()));
            transferred = true;
            return wrapped;
        } finally {
            if (!transferred) {
                ready.decoder().close();
                closes.incrementAndGet();
            }
        }
    }

    /** Wraps a Sleigh decoder with configurable faults and owner accounting for adapter tests. */
    static final class Decoder implements Aarch64Decoder {
        private final SleighDecoderFactory.Decoder delegate;
        private final Thread owner = Thread.currentThread();
        private Failure poisoned;
        private boolean closed;

        /** Creates a fault-injecting wrapper around the supplied Java decoder. */
        Decoder(SleighDecoderFactory.Decoder delegate) {
            this.delegate = delegate;
        }

        /** Lifts a fixed instruction window, optionally failing the window-level operation. */
        public LiftResult liftWindow(List<Integer> words, long pc) {
            return lift(words, pc);
        }

        /** Lifts one instruction and injects the configured translation failure when selected. */
        LiftResult lift(List<Integer> words, long pc) {
            if (Thread.currentThread() != owner)
                return new LiftResult.Failed(Failure.THREAD_VIOLATION);
            if (closed) return new LiftResult.Failed(Failure.CLOSED);
            if (poisoned != null) return new LiftResult.Failed(poisoned);
            lifts.incrementAndGet();
            if (observeLift != null) observeLift.accept(pc);
            if (fault == Fault.TRANSLATE || pc == failAtPc) {
                poisoned = Failure.TRANSLATE_FAILED;
                return new LiftResult.Failed(poisoned);
            }
            var result = delegate.liftWindow(words, pc);
            if (fault == Fault.INTERRUPT || pc == interruptAtPc) Thread.currentThread().interrupt();
            return result;
        }

        /**
         * Closes the wrapped decoder and updates live-owner accounting, including injected close
         * failures.
         */
        public CloseResult close() {
            var result = delegate.close();
            if (!(result instanceof CloseResult.Closed)) return result;
            if (!closed) {
                closed = true;
                closes.incrementAndGet();
            }
            return fault == Fault.CLOSE ? new CloseResult.Failed(Failure.CLEANUP_FAILED) : result;
        }
    }
}
