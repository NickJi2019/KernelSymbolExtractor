//package io.github.nickji2019.kernelsymbolextractor;
//
//import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
//import java.util.Map;
//import java.util.concurrent.atomic.AtomicInteger;
//
/// ** Test-only service: absent explicit thread-local setup the backend remains unavailable. */
//public final class FixtureDecoderFactory implements Aarch64Decoder.Factory {
//    record Word(int raw, Aarch64Decoder.Instruction typed) {}
//    record Fixture(Map<Long, Word> words, AtomicInteger opens, AtomicInteger closes) {}
//    static final ThreadLocal<Fixture> CURRENT = new ThreadLocal<>();
//    static final ThreadLocal<Error> DECODE_FATAL = new ThreadLocal<>();
//    static final ThreadLocal<Boolean> CLOSE_FAILED = new ThreadLocal<>();
//    @Override public Aarch64Decoder.OpenResult open() {
//        var fixture = CURRENT.get();
//        if (fixture == null) return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE);
//        fixture.opens().incrementAndGet();
//        return new Aarch64Decoder.OpenResult.Ready(new Aarch64Decoder() {
//            @Override public Step decodeOne(int word, long pc) {
//                if (DECODE_FATAL.get() != null) throw DECODE_FATAL.get();
//                var expected = fixture.words().get(pc);
//                if (expected == null) return new Step.Undecoded();
//                if (expected.raw() != word) throw new AssertionError("raw fixture mismatch at " + pc);
//                return new Step.Decoded(expected.typed());
//            }
//            @Override public CloseResult close() { fixture.closes().incrementAndGet(); return Boolean.TRUE.equals(CLOSE_FAILED.get())
//                    ? new CloseResult.Failed(Failure.CLEANUP_FAILED) : new CloseResult.Closed(); }
//        });
//    }
//}
