/*
 * Adapts the raw SLEIGH runtime to the ARM64 decoder interface.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support.*;
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop;
import java.io.*;
import java.util.*;

/** Sole production service. Each successful open transfers one thread-confined Java runtime. */
public final class SleighDecoderFactory implements Aarch64Decoder.Factory {
    /** Supplies bytes for the SLEIGH language definition. */
    @FunctionalInterface
    interface Input {
        /** Reads the language definition bytes or reports an I/O failure. */
        byte[] read() throws IOException;
    }

    private final Input input;

    /** Creates a factory using the default packaged SLEIGH language definition. */
    public SleighDecoderFactory() {
        this(SleighDecoderFactory::language);
    }

    /** Creates a factory that reads language bytes from the supplied input. */
    SleighDecoderFactory(Input input) {
        this.input = input;
    }

    /** Loads the packaged AArch64 SLEIGH language definition. */
    private static byte[] language() throws IOException {
        try (var input =
                SleighDecoderFactory.class.getResourceAsStream(
                        "/META-INF/kernel-symbol-extractor/sleigh/AARCH64.sla")) {
            if (input == null) throw new FileNotFoundException("SLEIGH language resource");
            var bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (true) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int count =
                        input.read(
                                buffer,
                                0,
                                Math.min(buffer.length, 2 * 1024 * 1024 + 1 - bytes.size()));
                if (count < 0) return bytes.toByteArray();
                if (count == 0) throw new IOException("No language read progress");
                bytes.write(buffer, 0, count);
                if (bytes.size() > 2 * 1024 * 1024) throw new LanguageIdentityException();
            }
        }
    }

    /** Creates the internal cancellation signal used to stop decoding. */
    private static OperationStop cancelled() {
        Thread.currentThread().interrupt();
        return new OperationStop(CancellationReason.CALLER_REQUEST);
    }

    /** Opens the SLEIGH runtime and maps setup failures to decoder outcomes. */
    @Override
    public Aarch64Decoder.OpenResult open() {
        RawSleighRuntime owned = null;
        boolean transferred = false;
        try {
            if (Thread.currentThread().isInterrupted()) throw cancelled();
            owned = new RawSleighRuntime(input.read());
            var decoder = new Decoder(owned);
            var ready = new Aarch64Decoder.OpenResult.Ready(decoder);
            transferred = true;
            return ready;
        } catch (LanguageIdentityException mismatch) {
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.VERSION_MISMATCH);
        } catch (OperationStop stop) {
            throw stop;
        } catch (InterruptedIOException stop) {
            throw cancelled();
        } catch (RuntimeFault fault) {
            if (fault.code == RuntimeFault.Code.CANCELLED) throw cancelled();
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED);
        } catch (Exception failure) {
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED);
        } finally {
            if (owned != null && !transferred) owned.close();
        }
    }

    /** Identifies a register range by address space, offset and byte size. */
    private record RegisterRange(int space, long offset, int size) {}

    /** Marks an operation that cannot be represented by the normalized semantics model. */
    private static final class Unsupported extends RuntimeException {}

    /** Lifts AArch64 instructions through SLEIGH and maps p-code into normalized semantics. */
    public static final class Decoder implements Aarch64Decoder {
        private final Thread owner = Thread.currentThread();
        private RawSleighRuntime runtime;
        private Failure poisoned;
        private final RegisterRange[] registers = new RegisterRange[43];
        private final int codeSpace, dataSpace;

        /** Creates a decoder around an initialized raw SLEIGH runtime. */
        Decoder(RawSleighRuntime runtime) throws Exception {
            this.runtime = runtime;
            codeSpace = runtime.codeSpaceId();
            dataSpace = runtime.dataSpaceId();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < 31; i++) names.add("x" + i);
            names.addAll(
                    List.of(
                            "sp",
                            "NG",
                            "ZR",
                            "CY",
                            "OV",
                            "pc",
                            "sp_el0",
                            "tmpCY",
                            "tmpOV",
                            "tmpNG",
                            "tmpZR",
                            "shift_carry"));
            for (int i = 0; i < names.size(); i++) {
                var reg = Objects.requireNonNull(runtime.register(names.get(i)));
                registers[i] =
                        new RegisterRange(
                                reg.getAddress().getAddressSpace().getSpaceID(),
                                reg.getAddress().getOffset(),
                                reg.getMinimumByteSize());
            }
        }

        /**
         * Lifts a four-word instruction window and converts supported p-code operations to
         * semantics.
         */
        @Override
        public LiftResult liftWindow(List<Integer> words, long pc) {
            if (Thread.currentThread() != owner)
                return new LiftResult.Failed(Failure.THREAD_VIOLATION);
            if (runtime == null) return new LiftResult.Failed(Failure.CLOSED);
            if (poisoned != null) return new LiftResult.Failed(poisoned);
            if (words == null || words.size() != 4 || words.stream().anyMatch(Objects::isNull))
                return new LiftResult.Failed(Failure.SEMANTIC_CONTRACT);
            try {
                var ops = runtime.lift(words.stream().mapToInt(Integer::intValue).toArray(), pc);
                var temporary = new LinkedHashMap<Long, Integer>();
                List<InstructionSemantics.Operation> result = new ArrayList<>();
                for (var op : ops) {
                    if (Thread.currentThread().isInterrupted()) throw cancelled();
                    var kind = kind(op.getOpcode());
                    var out = op.getOutput() == null ? null : node(op.getOutput(), temporary);
                    int begin = 0, count = op.getNumInputs();
                    if (count < 1 || count > 3) throw new IllegalArgumentException();
                    if (kind == InstructionSemantics.Kind.LOAD
                            || kind == InstructionSemantics.Kind.STORE) {
                        var space = op.getInput(0);
                        if (count != (kind == InstructionSemantics.Kind.LOAD ? 2 : 3)
                                || space.getAddress().getAddressSpace().getType()
                                        != AddressSpace.TYPE_CONSTANT
                                || space.getOffset() != dataSpace) throw new Unsupported();
                        begin = 1;
                    }
                    List<InstructionSemantics.Node> inputs = new ArrayList<>();
                    for (int i = begin; i < count; i++) {
                        var value = op.getInput(i);
                        if (i == 0
                                && (kind == InstructionSemantics.Kind.BRANCH
                                        || kind == InstructionSemantics.Kind.CONDITIONAL_BRANCH
                                        || kind == InstructionSemantics.Kind.CALL)) {
                            if (value.getAddress().getAddressSpace().getSpaceID() != codeSpace
                                    || value.getSize() != 8
                                    || (value.getOffset() & 3) != 0) throw new Unsupported();
                            inputs.add(
                                    new InstructionSemantics.Node(
                                            InstructionSemantics.Space.MACHINE_ADDRESS,
                                            value.getOffset(),
                                            0,
                                            8));
                        } else inputs.add(node(value, temporary));
                    }
                    result.add(new InstructionSemantics.Operation(kind, out, inputs));
                }
                return new LiftResult.Lifted(new InstructionSemantics(pc, words.get(0), result));
            } catch (OperationStop stop) {
                throw stop;
            } catch (InterruptedIOException stop) {
                throw cancelled();
            } catch (Unsupported unsupported) {
                return new LiftResult.Unknown(SemanticUnknown.UNSUPPORTED_EFFECT);
            } catch (RuntimeFault fault) {
                if (fault.code == RuntimeFault.Code.CANCELLED) throw cancelled();
                if (fault.code == RuntimeFault.Code.BUDGET)
                    return new LiftResult.Unknown(SemanticUnknown.BUDGET_EXHAUSTED);
                return fail(Failure.TRANSLATE_FAILED);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                return fail(Failure.SEMANTIC_CONTRACT);
            } catch (Exception failure) {
                return fail(Failure.TRANSLATE_FAILED);
            }
        }

        /** Maps an internal decoder failure to a failed lift result. */
        private LiftResult fail(Failure failure) {
            poisoned = failure;
            return new LiftResult.Failed(failure);
        }

        /**
         * Converts a SLEIGH varnode into a normalized node, assigning stable IDs to temporaries.
         */
        private InstructionSemantics.Node node(Varnode value, Map<Long, Integer> temps) {
            int size = value.getSize();
            if (size != 1 && size != 2 && size != 4 && size != 8) throw new Unsupported();
            int type = value.getAddress().getAddressSpace().getType();
            long offset = value.getOffset();
            if (type == AddressSpace.TYPE_CONSTANT)
                return new InstructionSemantics.Node(
                        InstructionSemantics.Space.CONSTANT, offset, 0, size);
            if (type == AddressSpace.TYPE_UNIQUE) {
                Integer id = temps.get(offset);
                if (id == null) {
                    if (temps.size() == 1024) throw new RuntimeFault(RuntimeFault.Code.BUDGET);
                    id = temps.size();
                    temps.put(offset, id);
                }
                return new InstructionSemantics.Node(
                        InstructionSemantics.Space.TEMPORARY, id, 0, size);
            }
            for (int i = 0; i < registers.length; i++) {
                var reg = registers[i];
                if (value.getAddress().getAddressSpace().getSpaceID() == reg.space
                        && offset >= reg.offset
                        && offset - reg.offset <= reg.size
                        && size <= reg.size - (offset - reg.offset))
                    return new InstructionSemantics.Node(
                            InstructionSemantics.Space.REGISTER,
                            i,
                            (int) (offset - reg.offset),
                            size);
            }
            throw new Unsupported();
        }

        /** Closes the raw runtime and maps cleanup success or failure to a decoder result. */
        @Override
        public CloseResult close() {
            if (Thread.currentThread() != owner)
                return new CloseResult.Failed(Failure.THREAD_VIOLATION);
            if (runtime == null) return new CloseResult.Closed();
            var owned = runtime;
            runtime = null;
            try {
                owned.close();
                return new CloseResult.Closed();
            } catch (RuntimeException failure) {
                return new CloseResult.Failed(Failure.CLEANUP_FAILED);
            }
        }
    }

    /** Maps a SLEIGH p-code opcode to the supported normalized operation kind. */
    private static InstructionSemantics.Kind kind(int op) {
        return switch (op) {
            case PcodeOp.COPY -> InstructionSemantics.Kind.COPY;
            case PcodeOp.LOAD -> InstructionSemantics.Kind.LOAD;
            case PcodeOp.STORE -> InstructionSemantics.Kind.STORE;
            case PcodeOp.INT_ADD -> InstructionSemantics.Kind.ADD;
            case PcodeOp.INT_SUB -> InstructionSemantics.Kind.SUBTRACT;
            case PcodeOp.INT_ZEXT -> InstructionSemantics.Kind.ZERO_EXTEND;
            case PcodeOp.INT_SEXT -> InstructionSemantics.Kind.SIGN_EXTEND;
            case PcodeOp.SUBPIECE -> InstructionSemantics.Kind.SUBPIECE;
            case PcodeOp.INT_EQUAL -> InstructionSemantics.Kind.EQUAL;
            case PcodeOp.INT_NOTEQUAL -> InstructionSemantics.Kind.NOT_EQUAL;
            case PcodeOp.BRANCH -> InstructionSemantics.Kind.BRANCH;
            case PcodeOp.CBRANCH -> InstructionSemantics.Kind.CONDITIONAL_BRANCH;
            case PcodeOp.CALL -> InstructionSemantics.Kind.CALL;
            case PcodeOp.RETURN -> InstructionSemantics.Kind.RETURN;
            case PcodeOp.INT_LEFT -> InstructionSemantics.Kind.SHIFT_LEFT;
            case PcodeOp.INT_OR -> InstructionSemantics.Kind.BIT_OR;
            case PcodeOp.INT_CARRY, PcodeOp.INT_SCARRY, PcodeOp.INT_SLESS ->
                    InstructionSemantics.Kind.OPAQUE_BOOLEAN;
            default -> throw new Unsupported();
        };
    }
}
