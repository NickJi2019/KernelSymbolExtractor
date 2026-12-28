/*
 * Stores the normalized operation semantics produced by the ARM64 lifter.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;

import java.util.List;
import java.util.Objects;

/** Detached, vendor-neutral effects of exactly one AArch64 instruction. */
@InternalEngineApi
public record InstructionSemantics(long pc, int word, List<Operation> operations) {
    public static final int TPIDR_EL1 = 44, TPIDR_EL2 = 45, REGISTER_COUNT = 46;

    /** Validates and stores an ordered immutable list of semantic operations. */
    public InstructionSemantics {
        if ((pc & 3) != 0) throw new IllegalArgumentException("pc");
        operations = List.copyOf(operations);
        if (operations.size() > 256) throw new IllegalArgumentException("operations");
    }

    /** Identifies the address spaces represented by lifted nodes. */
    public enum Space {
        CONSTANT,
        REGISTER,
        TEMPORARY,
        MACHINE_ADDRESS
    }

    /** Identifies semantic operation kinds supported by the lifter. */
    public enum Kind {
        COPY,
        LOAD,
        ADD,
        SUBTRACT,
        ZERO_EXTEND,
        SUBPIECE,
        EQUAL,
        NOT_EQUAL,
        BRANCH,
        CONDITIONAL_BRANCH,
        RETURN,
        SIGN_EXTEND,
        SHIFT_LEFT,
        BIT_OR,
        CALL,
        STORE,
        OPAQUE_BOOLEAN,
        SIGNED_LESS,
        UNSIGNED_LESS,
        UNSIGNED_LESS_EQUAL,
        SIGNED_BORROW,
        BIT_AND,
        SELECT,
        TRAP,
        LOAD_EXCLUSIVE,
        STORE_EXCLUSIVE,
        ATOMIC_COMPARE_EXCHANGE,
        ATOMIC_SET,
        ATOMIC_CLEAR,
        BIT_NOT,
        SHIFT_RIGHT,
        PREFETCH,
        BIT_XOR,
        NEGATE,
        BOOLEAN_NOT,
        BOOLEAN_AND,
        BOOLEAN_OR,
        EVENT_SIGNAL_LOCAL,
        WAIT_FOR_EVENT,
        MEMORY_BARRIER,
        YIELD_HINT,
        // Legal-access scalar projection only. Reads carry no known value; writes do not
        // establish read-back identity, interrupt delivery, or progress.
        OPAQUE_SYSTEM_READ,
        OPAQUE_SYSTEM_WRITE,
        ATOMIC_ADD,
        MULTIPLY,
        /** Unsigned quotient; a zero divisor produces zero. */
        UNSIGNED_DIVIDE_OR_ZERO,
        INDIRECT_CALL
    }

    /** Describes a value node by space, identifier, byte offset and size. */
    public record Node(Space space, long id, int byteOffset, int size) {
        /** Validates and stores a node's identifier and byte range. */
        public Node {
            Objects.requireNonNull(space);
            if (size != 1 && size != 2 && size != 4 && size != 8)
                throw new IllegalArgumentException("size");
            if (byteOffset < 0
                    || byteOffset > 8 - size
                    || space != Space.REGISTER && byteOffset != 0)
                throw new IllegalArgumentException("slice");
            if (space == Space.REGISTER
                            && (id < 0 || id >= REGISTER_COUNT
                                    || (id >= 32 && id <= 35 || id >= 38 && id <= 42)
                                            && (size != 1 || byteOffset != 0))
                    || space == Space.TEMPORARY && (id < 0 || id > 1023))
                throw new IllegalArgumentException("node");
            if (space == Space.MACHINE_ADDRESS && (size != 8 || (id & 3) != 0))
                throw new IllegalArgumentException("target");
        }
    }

    /** Output is null for control and store operations. */
    public record Operation(Kind kind, Node output, List<Node> inputs) {
        /** Describes a normalized operation and its input and output nodes. */
        public Operation {
            Objects.requireNonNull(kind);
            inputs = List.copyOf(inputs);
            int count =
                    switch (kind) {
                        case COPY, LOAD, ZERO_EXTEND, SIGN_EXTEND, BRANCH, RETURN, CALL, INDIRECT_CALL, MEMORY_BARRIER,
                                OPAQUE_SYSTEM_READ -> 1;
                        case EVENT_SIGNAL_LOCAL, WAIT_FOR_EVENT, YIELD_HINT -> 0;
                        case SELECT -> 3;
                        case TRAP, LOAD_EXCLUSIVE, BIT_NOT, NEGATE, BOOLEAN_NOT -> 1;
                        case ATOMIC_COMPARE_EXCHANGE -> 3;
                        default -> 2;
                    };
            boolean control = kind == Kind.YIELD_HINT || kind == Kind.EVENT_SIGNAL_LOCAL || kind == Kind.WAIT_FOR_EVENT
                    || kind == Kind.MEMORY_BARRIER || kind == Kind.PREFETCH || kind == Kind.TRAP || kind == Kind.BRANCH
                    || kind == Kind.CONDITIONAL_BRANCH || kind == Kind.RETURN || kind == Kind.CALL || kind == Kind.INDIRECT_CALL
                    || kind == Kind.STORE || kind == Kind.OPAQUE_SYSTEM_WRITE;
            if (inputs.size() != count || control != (output == null))
                throw new IllegalArgumentException("shape");
            if (output != null
                    && output.space() != Space.REGISTER
                    && output.space() != Space.TEMPORARY)
                throw new IllegalArgumentException("output");
            if (kind == Kind.BRANCH || kind == Kind.CONDITIONAL_BRANCH || kind == Kind.CALL) {
                if (inputs.get(0).space() != Space.MACHINE_ADDRESS)
                    throw new IllegalArgumentException("machineTarget");
            } else if (inputs.stream().anyMatch(n -> n.space() == Space.MACHINE_ADDRESS))
                throw new IllegalArgumentException("value");
            if (kind == Kind.CONDITIONAL_BRANCH && inputs.get(1).size() != 1)
                throw new IllegalArgumentException("condition");
            if (kind == Kind.MEMORY_BARRIER && (inputs.get(0).space() != Space.CONSTANT
                    || inputs.get(0).size() != 1 || inputs.get(0).id() < 0 || inputs.get(0).id() > 15))
                throw new IllegalArgumentException("barrierOption");
            if (kind == Kind.RETURN && inputs.get(0).size() != 8)
                throw new IllegalArgumentException("return");
            if (kind == Kind.INDIRECT_CALL && inputs.get(0).size() != 8)
                throw new IllegalArgumentException("callTarget");
            if (kind == Kind.STORE && inputs.get(0).size() != 8)
                throw new IllegalArgumentException("storeAddress");
            if (kind == Kind.OPAQUE_SYSTEM_READ || kind == Kind.OPAQUE_SYSTEM_WRITE) {
                Node register = inputs.get(0);
                if (register.space() != Space.CONSTANT || register.size() != 8
                        || register.id() < 0 || register.id() > 0xffff
                        || kind == Kind.OPAQUE_SYSTEM_WRITE && inputs.get(1).size() != 8)
                    throw new IllegalArgumentException("systemRegister");
            }
            if (output != null) {
                int a = inputs.get(0).size(), out = output.size();
                boolean valid = switch (kind) {
                    case COPY, BIT_NOT, NEGATE -> a == out;
                    case OPAQUE_SYSTEM_READ -> out == 8;
                    case BOOLEAN_NOT -> a == 1 && out == 1;
                    case BOOLEAN_AND, BOOLEAN_OR -> a == 1 && out == 1 && inputs.get(1).size() == 1;
                    case LOAD, LOAD_EXCLUSIVE -> a == 8;
                    case STORE_EXCLUSIVE -> a == 8 && out == 4;
                    case ATOMIC_COMPARE_EXCHANGE ->
                        a == 8 && inputs.get(1).size() == out&& inputs.get(2).size() == out;
                    case ATOMIC_SET, ATOMIC_CLEAR, ATOMIC_ADD -> a == 8 && inputs.get(1).size() == out;
                    case ADD, SUBTRACT, MULTIPLY, UNSIGNED_DIVIDE_OR_ZERO, BIT_OR, BIT_AND, BIT_XOR ->
                        a == out&& inputs.get(1).size() == out;
                    case ZERO_EXTEND, SIGN_EXTEND -> a < out;
                    case SUBPIECE ->
                        a >= out&& inputs.get(1).space() == Space.CONSTANT&& inputs.get(1).id() >= 0
                                && inputs.get(1).id() <= a - out;
                    case SHIFT_LEFT, SHIFT_RIGHT -> a == out&& inputs.get(1).size() <= 8;
                    case EQUAL, NOT_EQUAL, OPAQUE_BOOLEAN, SIGNED_LESS, UNSIGNED_LESS,
                            UNSIGNED_LESS_EQUAL, SIGNED_BORROW ->
                        out == 1 && a == inputs.get(1).size();
                    case SELECT ->
                        a == 1 && inputs.get(1).size() == out&& inputs.get(2).size() == out;
                    default -> false;
                };
                if (!valid) throw new IllegalArgumentException("width");
            }
        }
    }
}
