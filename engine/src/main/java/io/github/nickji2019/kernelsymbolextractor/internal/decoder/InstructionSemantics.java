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
        OPAQUE_BOOLEAN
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
                            && (id < 0
                                    || id > 42
                                    || (id >= 32 && id <= 35 || id >= 38)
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
                        case COPY, LOAD, ZERO_EXTEND, SIGN_EXTEND, BRANCH, RETURN, CALL -> 1;
                        default -> 2;
                    };
            boolean control =
                    kind == Kind.BRANCH
                            || kind == Kind.CONDITIONAL_BRANCH
                            || kind == Kind.RETURN
                            || kind == Kind.CALL
                            || kind == Kind.STORE;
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
            if (kind == Kind.RETURN && inputs.get(0).size() != 8)
                throw new IllegalArgumentException("return");
            if (kind == Kind.STORE && inputs.get(0).size() != 8)
                throw new IllegalArgumentException("storeAddress");
            if (output != null) {
                int a = inputs.get(0).size(), out = output.size();
                boolean valid =
                        switch (kind) {
                            case COPY -> a == out;
                            case LOAD -> a == 8;
                            case ADD, SUBTRACT, BIT_OR -> a == out && inputs.get(1).size() == out;
                            case ZERO_EXTEND, SIGN_EXTEND -> a < out;
                            case SUBPIECE ->
                                    a >= out
                                            && inputs.get(1).space() == Space.CONSTANT
                                            && inputs.get(1).id() >= 0
                                            && inputs.get(1).id() <= a - out;
                            case SHIFT_LEFT -> a == out && inputs.get(1).size() <= 8;
                            case EQUAL, NOT_EQUAL, OPAQUE_BOOLEAN ->
                                    out == 1 && a == inputs.get(1).size();
                            default -> false;
                        };
                if (!valid) throw new IllegalArgumentException("width");
            }
        }
    }
}
