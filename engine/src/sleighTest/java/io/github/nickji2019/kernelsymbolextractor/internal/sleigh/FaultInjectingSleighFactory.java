package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only decorator: all successful work uses the production adapter and wire parser. */
public final class FaultInjectingSleighFactory implements Aarch64Decoder.Factory {
    static final AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger(), lifts = new AtomicInteger();
    enum Fault { NONE, OPEN, TRANSLATE, CLOSE, INTERRUPT, VERSION, HANDOFF }
    static Fault fault = Fault.NONE;
    static long failAtPc = Long.MIN_VALUE;
    static final InternalError HANDOFF_ERROR = new InternalError("test decorator owner handoff");
    static int liveNative() {
        if (SleighLibrary.ensureLoaded() != null) return 0;
        return NativeBindings.liveNative();
    }
    static Aarch64Decoder.LiftResult parse(long[] wire, long pc, int word) { return SleighDecoderFactory.parse(wire, pc, word); }
    @Override public Aarch64Decoder.OpenResult open() {
        if (fault == Fault.OPEN) return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED);
        if (fault == Fault.VERSION) return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.VERSION_MISMATCH);
        var result = new SleighDecoderFactory().open();
        if (!(result instanceof Aarch64Decoder.OpenResult.Ready ready)) return result;
        opens.incrementAndGet();
        boolean transferred = false;
        try {
            if (fault == Fault.HANDOFF) throw HANDOFF_ERROR;
            var wrapped = new Aarch64Decoder.OpenResult.Ready(new Decoder((SleighDecoderFactory.Decoder) ready.decoder()));
            transferred = true;
            return wrapped;
        } finally {
            if (!transferred) { ready.decoder().close(); closes.incrementAndGet(); }
        }
    }
    static final class Decoder implements Aarch64Decoder {
        private final SleighDecoderFactory.Decoder delegate;
        private final Thread owner = Thread.currentThread();
        private Failure poisoned;
        private boolean closed;
        Decoder(SleighDecoderFactory.Decoder delegate) { this.delegate = delegate; }
        public LiftResult liftWindow(List<Integer> words, long pc) { return lift(words, pc, 256); }
        LiftResult lift(List<Integer> words, long pc, int budget) {
            if (Thread.currentThread() != owner) return new LiftResult.Failed(Failure.THREAD_VIOLATION);
            if (closed) return new LiftResult.Failed(Failure.CLOSED);
            if (poisoned != null) return new LiftResult.Failed(poisoned);
            lifts.incrementAndGet();
            if (fault == Fault.TRANSLATE || pc == failAtPc) {
                poisoned = Failure.TRANSLATE_FAILED;
                return new LiftResult.Failed(poisoned);
            }
            var result = delegate.lift(words, pc, budget);
            if (fault == Fault.INTERRUPT) Thread.currentThread().interrupt();
            return result;
        }
        public CloseResult close() {
            var result = delegate.close();
            if (!(result instanceof CloseResult.Closed)) return result;
            if (!closed) { closed = true; closes.incrementAndGet(); }
            return fault == Fault.CLOSE ? new CloseResult.Failed(Failure.CLEANUP_FAILED) : result;
        }
    }
}
