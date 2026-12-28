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
        private final RegisterRange[] registers = new RegisterRange[InstructionSemantics.REGISTER_COUNT];
        private final int codeSpace, dataSpace;

        /** Creates a decoder around an initialized raw SLEIGH runtime. */
        Decoder(RawSleighRuntime runtime) throws Exception {
            this.runtime = runtime;
            codeSpace = runtime.codeSpaceId();
            dataSpace = runtime.dataSpaceId();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < 31; i++) names.add("x" + i);
            names.addAll(List.of("sp", "NG", "ZR", "CY", "OV", "pc", "sp_el0", "tmpCY", "tmpOV",
                    "tmpNG", "tmpZR", "shift_carry", "daif", "tpidr_el1", "tpidr_el2"));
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
         * Keeps atomic identity that raw p-code may reduce to ordinary loads and stores.
         * Only inputs are exposed for writes; runtime continuation requires additional proof.
         */
        private InstructionSemantics atomic(int word, long pc) {
            int width = 1 << (word >>> 30);
            int rn = (word >>> 5) & 31, rt = word & 31, rs = (word >>> 16) & 31;
            var address =
                    new InstructionSemantics.Node(InstructionSemantics.Space.REGISTER, rn, 0, 8);
            InstructionSemantics.Kind kind;
            List<InstructionSemantics.Node> inputs;
            if ((word & 0x3fff7c00) == 0x085f7c00) {
                var destination = new InstructionSemantics.Node(rt == 31
                                ? InstructionSemantics.Space.TEMPORARY
                                : InstructionSemantics.Space.REGISTER,
                        rt == 31 ? 0 : rt, 0, width);
                var load = new InstructionSemantics.Operation(
                        InstructionSemantics.Kind.LOAD_EXCLUSIVE, destination, List.of(address));
                if (width == 8 || rt == 31)
                    return new InstructionSemantics(pc, word, List.of(load));
                return new InstructionSemantics(pc, word,
                        List.of(load,
                                new InstructionSemantics.Operation(
                                        InstructionSemantics.Kind.ZERO_EXTEND,
                                        new InstructionSemantics.Node(
                                                InstructionSemantics.Space.REGISTER, rt, 0, 8),
                                        List.of(destination))));
            } else if ((word & 0x3fe07c00) == 0x08007c00) {
                kind = InstructionSemantics.Kind.STORE_EXCLUSIVE;
                inputs = List.of(address, atomicRegister(rt, width));
            } else if ((word & 0x3fa07c00) == 0x08a07c00) {
                kind = InstructionSemantics.Kind.ATOMIC_COMPARE_EXCHANGE;
                inputs = List.of(address, atomicRegister(rs, width), atomicRegister(rt, width));
            } else if ((word & 0x3f20fc00) == 0x38200000) {
                kind = InstructionSemantics.Kind.ATOMIC_ADD;
                inputs = List.of(address, atomicRegister(rs, width));
            } else if ((word & 0x3f20fc00) == 0x38203000) {
                kind = InstructionSemantics.Kind.ATOMIC_SET;
                inputs = List.of(address, atomicRegister(rs, width));
            } else if ((word & 0x3f20fc00) == 0x38201000) {
                kind = InstructionSemantics.Kind.ATOMIC_CLEAR;
                inputs = List.of(address, atomicRegister(rs, width));
            } else
                return null;
            int resultRegister = kind == InstructionSemantics.Kind.STORE_EXCLUSIVE
                            || kind == InstructionSemantics.Kind.ATOMIC_COMPARE_EXCHANGE
                    ? rs
                    : rt;
            int resultWidth = kind == InstructionSemantics.Kind.STORE_EXCLUSIVE ? 4 : width;
            var output = new InstructionSemantics.Node(resultRegister == 31
                            ? InstructionSemantics.Space.TEMPORARY
                            : InstructionSemantics.Space.REGISTER,
                    resultRegister == 31 ? 0 : resultRegister, 0, resultWidth);
            return new InstructionSemantics(
                    pc, word, List.of(new InstructionSemantics.Operation(kind, output, inputs)));
        }

        private static InstructionSemantics.Node atomicRegister(int register, int width) {
            return new InstructionSemantics.Node(register == 31
                            ? InstructionSemantics.Space.CONSTANT
                            : InstructionSemantics.Space.REGISTER,
                    register == 31 ? 0 : register, 0, width);
        }

        /** Recognizes the complete SLEIGH zero-guarded divide, never a bare INT_DIV. */
        private List<InstructionSemantics.Operation> guardedDivide(PcodeOp[] ops) {
            if (ops.length < 5) return null;
            int prefix = ops.length - 5;
            var init = ops[prefix]; var test = ops[prefix + 1]; var skip = ops[prefix + 2];
            var divide = ops[prefix + 3]; var finish = ops[prefix + 4];
            if (init.getOpcode() != PcodeOp.COPY || init.getNumInputs() != 1
                    || test.getOpcode() != PcodeOp.INT_EQUAL || test.getNumInputs() != 2
                    || skip.getOpcode() != PcodeOp.CBRANCH || skip.getNumInputs() != 2
                    || divide.getOpcode() != PcodeOp.INT_DIV || divide.getNumInputs() != 2
                    || (finish.getOpcode() != PcodeOp.COPY && finish.getOpcode() != PcodeOp.INT_ZEXT)
                    || finish.getNumInputs() != 1) return null;
            var quotient = init.getOutput(); var condition = test.getOutput();
            if (quotient == null || condition == null || quotient.getSize() != 4 && quotient.getSize() != 8
                    || quotient.getAddress().getAddressSpace().getType() != AddressSpace.TYPE_UNIQUE
                    || condition.getAddress().getAddressSpace().getType() != AddressSpace.TYPE_UNIQUE
                    || condition.getSize() != 1 || sameNode(quotient, condition)
                    || !constantNode(init.getInput(0), 0) || init.getInput(0).getSize() != quotient.getSize()
                    || !constantNode(test.getInput(1), 0) || test.getInput(1).getSize() != quotient.getSize()
                    || !sameNode(test.getInput(0), divide.getInput(1))
                    || !constantNode(skip.getInput(0), 2) || !sameNode(skip.getInput(1), condition)
                    || !sameNode(divide.getOutput(), quotient) || !sameNode(finish.getInput(0), quotient)
                    || divide.getInput(0).getSize() != quotient.getSize()
                    || divide.getInput(1).getSize() != quotient.getSize()
                    || sameNode(divide.getInput(0), quotient) || sameNode(divide.getInput(1), quotient)
                    || sameNode(divide.getInput(0), condition) || sameNode(divide.getInput(1), condition)) return null;
            var temporary = new LinkedHashMap<Long, Integer>();
            var normalized = new ArrayList<InstructionSemantics.Operation>();
            for (int i = 0; i < prefix; i++) {
                var copy = ops[i];
                if (copy.getOpcode() != PcodeOp.COPY || copy.getNumInputs() != 1 || copy.getOutput() == null
                        || copy.getOutput().getAddress().getAddressSpace().getType() != AddressSpace.TYPE_UNIQUE
                        || !constantNode(copy.getInput(0), 0)
                        || copy.getInput(0).getSize() != copy.getOutput().getSize()
                        || sameNode(copy.getOutput(), quotient) || sameNode(copy.getOutput(), condition)) return null;
                normalized.add(new InstructionSemantics.Operation(InstructionSemantics.Kind.COPY,
                        node(copy.getOutput(), temporary), List.of(node(copy.getInput(0), temporary))));
            }
            var result = node(quotient, temporary);
            normalized.add(new InstructionSemantics.Operation(InstructionSemantics.Kind.UNSIGNED_DIVIDE_OR_ZERO,
                            result, List.of(node(divide.getInput(0), temporary), node(divide.getInput(1), temporary))));
            normalized.add(new InstructionSemantics.Operation(finish.getOpcode() == PcodeOp.COPY
                            ? InstructionSemantics.Kind.COPY : InstructionSemantics.Kind.ZERO_EXTEND,
                            node(finish.getOutput(), temporary), List.of(result)));
            return List.copyOf(normalized);
        }

        private static boolean sameNode(Varnode a, Varnode b) {
            return a != null && b != null && a.getSize() == b.getSize() && a.getAddress().equals(b.getAddress());
        }

        private static boolean constantNode(Varnode node, long value) {
            return node.getAddress().getAddressSpace().getType() == AddressSpace.TYPE_CONSTANT
                    && node.getOffset() == value;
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
            if ((words.get(0) & 0xffc00000) == 0xf9800000) {
                int word = words.get(0);
                return new LiftResult.Lifted(new InstructionSemantics(pc, word,
                        List.of(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.PREFETCH, null,
                                List.of(new InstructionSemantics.Node(
                                                InstructionSemantics.Space.REGISTER,
                                                (word >>> 5) & 31, 0, 8),
                                        new InstructionSemantics.Node(
                                                InstructionSemantics.Space.CONSTANT,
                                                ((word >>> 10) & 0xfff) * 8L, 0, 8))))));
            }
            int firstWord = words.get(0);
            // ICC_PMR_EL1 only: its priority/security view is not a full-width COPY.
            // Keep the access in the trace; the scalar interpreter must treat reads as
            // unknown, even after a write. Other system control registers are not admitted.
            int systemAccess = firstWord & 0xffffffe0;
            if (systemAccess == 0xd5384600 || systemAccess == 0xd5184600) {
                int rt = firstWord & 31;
                var register = new InstructionSemantics.Node(
                        InstructionSemantics.Space.CONSTANT, (firstWord >>> 5) & 0xffff, 0, 8);
                if (systemAccess == 0xd5184600)
                    return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord,
                            List.of(new InstructionSemantics.Operation(
                                    InstructionSemantics.Kind.OPAQUE_SYSTEM_WRITE, null,
                                    List.of(register, atomicRegister(rt, 8))))));
                var output = new InstructionSemantics.Node(rt == 31
                                ? InstructionSemantics.Space.TEMPORARY
                                : InstructionSemantics.Space.REGISTER,
                        rt == 31 ? 0 : rt, 0, 8);
                return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord,
                        List.of(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.OPAQUE_SYSTEM_READ, output,
                                List.of(register)))));
            }
            // FEAT_LRCPC LDAPR, no-offset 32/64-bit forms only. The fixed SLA uses an
            // unmapped scratch register and omits explicit W-to-X zero extension here.
            // Preserve local load semantics; this is not a cross-PE ordering proof.
            if ((firstWord & 0xbffffc00) == 0xb8bfc000) {
                int width = (firstWord >>> 30) == 3 ? 8 : 4;
                int rn = (firstWord >>> 5) & 31, rt = firstWord & 31;
                var address = new InstructionSemantics.Node(
                        InstructionSemantics.Space.REGISTER, rn, 0, 8);
                var destination = new InstructionSemantics.Node(rt == 31
                                ? InstructionSemantics.Space.TEMPORARY
                                : InstructionSemantics.Space.REGISTER,
                        rt == 31 ? 0 : rt, 0, width);
                var load = new InstructionSemantics.Operation(
                        InstructionSemantics.Kind.LOAD, destination, List.of(address));
                if (width == 8 || rt == 31)
                    return new LiftResult.Lifted(
                            new InstructionSemantics(pc, firstWord, List.of(load)));
                var extend = new InstructionSemantics.Operation(
                        InstructionSemantics.Kind.ZERO_EXTEND,
                        new InstructionSemantics.Node(
                                InstructionSemantics.Space.REGISTER, rt, 0, 8),
                        List.of(destination));
                return new LiftResult.Lifted(
                        new InstructionSemantics(pc, firstWord, List.of(load, extend)));
            }
            if (firstWord == 0xd503203f)
                return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord,
                        List.of(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.YIELD_HINT, null, List.of()))));
            if (firstWord == 0xd50320bf || firstWord == 0xd503205f) {
                var kind = firstWord == 0xd50320bf ? InstructionSemantics.Kind.EVENT_SIGNAL_LOCAL
                                                  : InstructionSemantics.Kind.WAIT_FOR_EVENT;
                return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord,
                        List.of(new InstructionSemantics.Operation(kind, null, List.of()))));
            }
            if ((firstWord & 0xfffff0ff) == 0xd50330bf && ((firstWord >>> 8) & 3) != 0) {
                var option = new InstructionSemantics.Node(InstructionSemantics.Space.CONSTANT,
                        (firstWord >>> 8) & 15, 0, 1);
                return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord,
                        List.of(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.MEMORY_BARRIER, null, List.of(option)))));
            }
            if ((firstWord & 0x3fe07c00) == 0x08007c00) {
                int status = (firstWord >>> 16) & 31;
                int data = firstWord & 31, address = (firstWord >>> 5) & 31;
                if (status == data || status == address && address != 31)
                    return new LiftResult.Unknown(SemanticUnknown.UNSUPPORTED_EFFECT);
            }
            var atomic = atomic(words.get(0), pc);
            if (atomic != null)
                return new LiftResult.Lifted(atomic);
            // BRK raises a synchronous exception; it does not establish a no-return edge.
            if ((words.get(0) & 0xffe0001f) == 0xd4200000) {
                var immediate = new InstructionSemantics.Node(
                        InstructionSemantics.Space.CONSTANT, (words.get(0) >>> 5) & 0xffff, 0, 4);
                return new LiftResult.Lifted(new InstructionSemantics(pc, words.get(0),
                        List.of(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.TRAP, null, List.of(immediate)))));
            }
            try {
                var ops = runtime.lift(words.stream().mapToInt(Integer::intValue).toArray(), pc);
                var division = guardedDivide(ops);
                if (division != null) return new LiftResult.Lifted(new InstructionSemantics(pc, firstWord, division));
                var temporary = new LinkedHashMap<Long, Integer>();
                List<InstructionSemantics.Operation> result = new ArrayList<>();
                for (int index = 0; index < ops.length; index++) {
                    var op = ops[index];
                    // A local conditional skip over one COPY is a select, not a machine branch.
                    if (op.getOpcode() == PcodeOp.CBRANCH
                            && op.getInput(0).getAddress().getAddressSpace().getType()
                                    == AddressSpace.TYPE_CONSTANT
                            && op.getInput(0).getOffset() == 2 && index + 1 < ops.length
                            && ops[index + 1].getOpcode() == PcodeOp.COPY) {
                        var copy = ops[++index];
                        var destination = node(copy.getOutput(), temporary);
                        result.add(new InstructionSemantics.Operation(
                                InstructionSemantics.Kind.SELECT, destination,
                                List.of(node(op.getInput(1), temporary), destination,
                                        node(copy.getInput(0), temporary))));
                        continue;
                    }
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
            case PcodeOp.INT_MULT -> InstructionSemantics.Kind.MULTIPLY;
            case PcodeOp.INT_ZEXT -> InstructionSemantics.Kind.ZERO_EXTEND;
            case PcodeOp.INT_SEXT -> InstructionSemantics.Kind.SIGN_EXTEND;
            case PcodeOp.SUBPIECE -> InstructionSemantics.Kind.SUBPIECE;
            case PcodeOp.INT_EQUAL -> InstructionSemantics.Kind.EQUAL;
            case PcodeOp.INT_NOTEQUAL -> InstructionSemantics.Kind.NOT_EQUAL;
            case PcodeOp.BRANCH -> InstructionSemantics.Kind.BRANCH;
            case PcodeOp.CBRANCH -> InstructionSemantics.Kind.CONDITIONAL_BRANCH;
            case PcodeOp.CALL -> InstructionSemantics.Kind.CALL;
            case PcodeOp.CALLIND -> InstructionSemantics.Kind.INDIRECT_CALL;
            case PcodeOp.RETURN -> InstructionSemantics.Kind.RETURN;
            case PcodeOp.BOOL_NEGATE -> InstructionSemantics.Kind.BOOLEAN_NOT;
            case PcodeOp.BOOL_AND -> InstructionSemantics.Kind.BOOLEAN_AND;
            case PcodeOp.BOOL_OR -> InstructionSemantics.Kind.BOOLEAN_OR;
            case PcodeOp.INT_XOR -> InstructionSemantics.Kind.BIT_XOR;
            case PcodeOp.INT_2COMP -> InstructionSemantics.Kind.NEGATE;
            case PcodeOp.INT_RIGHT -> InstructionSemantics.Kind.SHIFT_RIGHT;
            case PcodeOp.INT_NEGATE -> InstructionSemantics.Kind.BIT_NOT;
            case PcodeOp.INT_LEFT -> InstructionSemantics.Kind.SHIFT_LEFT;
            case PcodeOp.INT_OR -> InstructionSemantics.Kind.BIT_OR;
            case PcodeOp.INT_SLESS -> InstructionSemantics.Kind.SIGNED_LESS;
            case PcodeOp.INT_LESS -> InstructionSemantics.Kind.UNSIGNED_LESS;
            case PcodeOp.INT_LESSEQUAL -> InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL;
            case PcodeOp.INT_SBORROW -> InstructionSemantics.Kind.SIGNED_BORROW;
            case PcodeOp.INT_AND -> InstructionSemantics.Kind.BIT_AND;
            case PcodeOp.INT_CARRY, PcodeOp.INT_SCARRY -> InstructionSemantics.Kind.OPAQUE_BOOLEAN;
            default -> throw new Unsupported();
        };
    }
}
