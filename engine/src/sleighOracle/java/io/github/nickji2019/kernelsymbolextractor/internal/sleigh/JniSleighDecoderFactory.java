package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InstructionSemantics;
import java.util.*;

/** The single platform-neutral SLEIGH adapter, discovered through the decoder SPI. */
public final class JniSleighDecoderFactory implements Aarch64Decoder.Factory {
    @Override public Aarch64Decoder.OpenResult open() {
        var failure = SleighLibrary.ensureLoaded();
        if (failure != null) return new Aarch64Decoder.OpenResult.Failed(failure);
        long[] result = NativeBindings.openNative(SleighLibrary.language());
        if (result == null || result.length != 3 || result[0] != 3 || result[1] != 0 || result[2] == 0)
            return new Aarch64Decoder.OpenResult.Failed(result != null && result.length == 3 && result[1] == 5
                    ? Aarch64Decoder.Failure.ALLOCATION_FAILED : Aarch64Decoder.Failure.OPEN_FAILED);
        boolean transferred = false;
        try {
            var ready = new Aarch64Decoder.OpenResult.Ready(new Decoder(result[2]));
            transferred = true;
            return ready;
        } finally {
            if (!transferred) NativeBindings.closeNative(result[2]);
        }
    }
    static final class Decoder implements Aarch64Decoder {
        private final Thread thread = Thread.currentThread();
        private long pointer;
        private Failure poisoned;
        Decoder(long pointer) { this.pointer = pointer; }
        @Override public LiftResult liftWindow(List<Integer> words, long pc) { return lift(words, pc, 256); }
        LiftResult lift(List<Integer> words, long pc, int budget) {
            if (Thread.currentThread() != thread) return new LiftResult.Failed(Failure.THREAD_VIOLATION);
            if (pointer == 0) return new LiftResult.Failed(Failure.CLOSED);
            if (poisoned != null) return new LiftResult.Failed(poisoned);
            if (words == null || words.size() != 4 || words.stream().anyMatch(Objects::isNull))
                return new LiftResult.Failed(Failure.SEMANTIC_CONTRACT);
            LiftResult result = parse(NativeBindings.liftNative(pointer, words.stream().mapToInt(Integer::intValue).toArray(), pc, budget), pc, words.get(0));
            if (result instanceof LiftResult.Failed failed) poisoned = failed.failure();
            return result;
        }
        @Override public CloseResult close() {
            if (Thread.currentThread() != thread) return new CloseResult.Failed(Failure.THREAD_VIOLATION);
            if (pointer != 0) { long owned = pointer; pointer = 0; NativeBindings.closeNative(owned); }
            return new CloseResult.Closed();
        }
    }
    private static InstructionSemantics.Node node(long[] wire, int at, boolean output) {
        int space = Math.toIntExact(wire[at]);
        if (output && space == 0) {
            if (wire[at+1] != 0 || wire[at+2] != 0 || wire[at+3] != 0) throw new IllegalArgumentException();
            return null;
        }
        InstructionSemantics.Space kind = switch (space) {
            case 1 -> InstructionSemantics.Space.CONSTANT;
            case 2 -> InstructionSemantics.Space.REGISTER;
            case 3 -> InstructionSemantics.Space.TEMPORARY;
            case 4 -> InstructionSemantics.Space.MACHINE_ADDRESS;
            default -> throw new IllegalArgumentException();
        };
        return new InstructionSemantics.Node(kind, wire[at+1], Math.toIntExact(wire[at+2]), Math.toIntExact(wire[at+3]));
    }
    static Aarch64Decoder.LiftResult parse(long[] wire, long pc, int word) {
        try {
            if (wire == null || wire.length < 4 || wire.length > 4612 || wire[0] != 3)
                throw new IllegalArgumentException();
            if (wire[1] != 0) {
                if (wire.length != 4 || wire[2] != 0 || wire[3] != 0) throw new IllegalArgumentException();
                return switch (Math.toIntExact(wire[1])) {
                    case 1 -> new Aarch64Decoder.LiftResult.Unknown(Aarch64Decoder.SemanticUnknown.UNSUPPORTED_EFFECT);
                    case 2 -> new Aarch64Decoder.LiftResult.Unknown(Aarch64Decoder.SemanticUnknown.BUDGET_EXHAUSTED);
                    case 3 -> new Aarch64Decoder.LiftResult.Failed(Aarch64Decoder.Failure.TRANSLATE_FAILED);
                    case 4 -> new Aarch64Decoder.LiftResult.Failed(Aarch64Decoder.Failure.SEMANTIC_CONTRACT);
                    case 5 -> new Aarch64Decoder.LiftResult.Failed(Aarch64Decoder.Failure.ALLOCATION_FAILED);
                    default -> throw new IllegalArgumentException();
                };
            }
            if (wire[2] != 4 || wire[3] < 0 || wire[3] > 256) throw new IllegalArgumentException();
            List<InstructionSemantics.Operation> operations = new ArrayList<>();
            int at = 4;
            for (int i = 0; i < wire[3]; i++) {
                if (at > wire.length - 6) throw new IllegalArgumentException();
                InstructionSemantics.Kind kind = switch (Math.toIntExact(wire[at++])) {
                    case 1 -> InstructionSemantics.Kind.COPY;
                    case 2 -> InstructionSemantics.Kind.LOAD;
                    case 3 -> InstructionSemantics.Kind.ADD;
                    case 4 -> InstructionSemantics.Kind.SUBTRACT;
                    case 5 -> InstructionSemantics.Kind.ZERO_EXTEND;
                    case 6 -> InstructionSemantics.Kind.SUBPIECE;
                    case 7 -> InstructionSemantics.Kind.EQUAL;
                    case 8 -> InstructionSemantics.Kind.NOT_EQUAL;
                    case 9 -> InstructionSemantics.Kind.BRANCH;
                    case 10 -> InstructionSemantics.Kind.CONDITIONAL_BRANCH;
                    case 11 -> InstructionSemantics.Kind.RETURN;
                    case 12 -> InstructionSemantics.Kind.SIGN_EXTEND;
                    case 13 -> InstructionSemantics.Kind.SHIFT_LEFT;
                    case 14 -> InstructionSemantics.Kind.BIT_OR;
                    case 15 -> InstructionSemantics.Kind.CALL;
                    case 16 -> InstructionSemantics.Kind.STORE;
                    case 17 -> InstructionSemantics.Kind.OPAQUE_BOOLEAN;
                    default -> throw new IllegalArgumentException();
                };
                InstructionSemantics.Node output = node(wire, at, true); at += 4;
                int count = Math.toIntExact(wire[at++]);
                if (count < 1 || count > 3 || at > wire.length - count * 4) throw new IllegalArgumentException();
                List<InstructionSemantics.Node> inputs = new ArrayList<>();
                for (int j = 0; j < count; j++) { inputs.add(node(wire, at, false)); at += 4; }
                operations.add(new InstructionSemantics.Operation(kind, output, inputs));
            }
            if (at != wire.length) throw new IllegalArgumentException();
            return new Aarch64Decoder.LiftResult.Lifted(new InstructionSemantics(pc, word, operations));
        } catch (IllegalArgumentException | IndexOutOfBoundsException | ArithmeticException failure) {
            return new Aarch64Decoder.LiftResult.Failed(Aarch64Decoder.Failure.SEMANTIC_CONTRACT);
        }
    }
}
