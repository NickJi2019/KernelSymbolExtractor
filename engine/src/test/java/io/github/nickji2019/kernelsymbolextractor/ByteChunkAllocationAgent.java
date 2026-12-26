/*
 * Provides a Java agent that can deterministically fail ByteBuffer allocation in tests without
 * changing application code.
 */

package io.github.nickji2019.kernelsymbolextractor;

import java.io.ByteArrayOutputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;

/** Test-JVM-only allocation fault at ByteChunk.copyOf's ByteBuffer.allocate call. */
public final class ByteChunkAllocationAgent {
    private static final String TARGET =
            "io/github/nickji2019/kernelsymbolextractor/api/resource/ByteChunk";
    private static final String ORIGINAL_OWNER = "java/nio/ByteBuffer";
    private static final String REPLACEMENT_OWNER =
            "io/github/nickji2019/kernelsymbolextractor/ByteChunkAllocationAgent";
    private static final ThreadLocal<FailureState> FAILURE =
            ThreadLocal.withInitial(FailureState::new);

    /** Prevents construction of the allocation agent utility class. */
    private ByteChunkAllocationAgent() {}

    /** Registers the allocation transformer when the test JVM starts. */
    public static void premain(String arguments, Instrumentation instrumentation) {
        instrumentation.addTransformer(new Transformer());
    }

    /** Allocates a ByteBuffer, consuming the armed one-shot failure when applicable. */
    public static ByteBuffer allocate(int capacity) {
        FailureState state = FAILURE.get();
        if (state.armed) {
            state.armed = false;
            state.consumed = true;
            throw new OutOfMemoryError("controlled ByteChunk.copyOf allocation failure");
        }
        return ByteBuffer.allocate(capacity);
    }

    /** Arms the next intercepted allocation to fail. */
    static void failNextAllocation() {
        FailureState state = FAILURE.get();
        if (state.armed) {
            throw new IllegalStateException("an allocation failure is already armed");
        }
        state.armed = true;
        state.consumed = false;
    }

    /** Reports whether the armed allocation failure was consumed. */
    static boolean failureWasConsumed() {
        return FAILURE.get().consumed;
    }

    /** Clears the pending failure and reports whether one was armed. */
    static boolean clearFailure() {
        boolean consumed = FAILURE.get().consumed;
        FAILURE.remove();
        return consumed;
    }

    /** Rewrites the target allocation call in a class file to route it through the agent hook. */
    private static byte[] replaceCopyOfAllocation(byte[] input) {
        int constantPoolCount = unsignedShort(input, 8);
        int[] tags = new int[constantPoolCount];
        int[] first = new int[constantPoolCount];
        int[] second = new int[constantPoolCount];
        String[] utf8 = new String[constantPoolCount];
        int cursor = 10;
        for (int index = 1; index < constantPoolCount; index++) {
            int tag = input[cursor++] & 0xff;
            tags[index] = tag;
            switch (tag) {
                case 1 -> {
                    int length = unsignedShort(input, cursor);
                    cursor += 2;
                    utf8[index] = new String(input, cursor, length, StandardCharsets.UTF_8);
                    cursor += length;
                }
                case 3, 4 -> cursor += 4;
                case 5, 6 -> {
                    cursor += 8;
                    index++;
                }
                case 7, 8, 16, 19, 20 -> {
                    first[index] = unsignedShort(input, cursor);
                    cursor += 2;
                }
                case 9, 10, 11, 12, 17, 18 -> {
                    first[index] = unsignedShort(input, cursor);
                    second[index] = unsignedShort(input, cursor + 2);
                    cursor += 4;
                }
                case 15 -> cursor += 3;
                default ->
                        throw new IllegalArgumentException("unknown classfile constant tag " + tag);
            }
        }
        int poolEnd = cursor;
        int replacementUtf8Index = constantPoolCount;
        int replacementClassIndex = constantPoolCount + 1;
        int replacementMethodIndex = constantPoolCount + 2;
        int matchingCalls = 0;
        int copyOfCallOffset = -1;
        int allocationNameAndType = -1;

        cursor = poolEnd + 6;
        int interfaceCount = unsignedShort(input, cursor);
        cursor += 2 + (interfaceCount * 2);
        cursor = skipMembers(input, cursor); // fields
        int methodCount = unsignedShort(input, cursor);
        cursor += 2;
        for (int method = 0; method < methodCount; method++) {
            int methodNameIndex = unsignedShort(input, cursor + 2);
            int methodDescriptorIndex = unsignedShort(input, cursor + 4);
            boolean copyOf =
                    "copyOf".equals(utf8[methodNameIndex])
                            && "(Ljava/nio/ByteBuffer;)Lio/github/nickji2019/kernelsymbolextractor/api/resource/ByteChunk;"
                                    .equals(utf8[methodDescriptorIndex]);
            int attributeCount = unsignedShort(input, cursor + 6);
            cursor += 8;
            for (int attribute = 0; attribute < attributeCount; attribute++) {
                int attributeNameIndex = unsignedShort(input, cursor);
                int attributeLength = unsignedInt(input, cursor + 2);
                int attributeInfo = cursor + 6;
                if ("Code".equals(utf8[attributeNameIndex])) {
                    int codeLength = unsignedInt(input, attributeInfo + 4);
                    int codeStart = attributeInfo + 8;
                    for (int position = codeStart; position < codeStart + codeLength; ) {
                        int opcode = input[position] & 0xff;
                        if (opcode == 0xb8) {
                            int methodReference = unsignedShort(input, position + 1);
                            if (tags[methodReference] == 10
                                    && isAllocationMethod(
                                            first[methodReference],
                                            second[methodReference],
                                            tags,
                                            first,
                                            second,
                                            utf8)) {
                                matchingCalls++;
                                if (!copyOf)
                                    throw new IllegalArgumentException(
                                            "ByteBuffer.allocate call exists outside ByteChunk.copyOf");
                                copyOfCallOffset = position + 1;
                                allocationNameAndType = second[methodReference];
                            }
                        }
                        position += instructionLength(input, position, codeStart + codeLength);
                    }
                }
                cursor = attributeInfo + attributeLength;
            }
        }
        if (matchingCalls != 1 || copyOfCallOffset < 0) {
            throw new IllegalArgumentException(
                    "expected exactly one ByteChunk.copyOf ByteBuffer.allocate call; found "
                            + matchingCalls);
        }

        byte[] replacementName = REPLACEMENT_OWNER.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output =
                new ByteArrayOutputStream(input.length + replacementName.length + 16);
        output.write(input, 0, 8);
        writeU2(output, constantPoolCount + 3);
        output.write(input, 10, poolEnd - 10);
        output.write(1);
        writeU2(output, replacementName.length);
        output.writeBytes(replacementName);
        output.write(7);
        writeU2(output, replacementUtf8Index);
        output.write(10);
        writeU2(output, replacementClassIndex);
        writeU2(output, allocationNameAndType);
        output.write(input, poolEnd, input.length - poolEnd);
        byte[] transformed = output.toByteArray();
        int shiftedCallOffset = copyOfCallOffset + (11 + replacementName.length);
        transformed[shiftedCallOffset] = (byte) (replacementMethodIndex >>> 8);
        transformed[shiftedCallOffset + 1] = (byte) replacementMethodIndex;
        return transformed;
    }

    /** Skips a field or method member and returns the next class-file cursor. */
    private static int skipMembers(byte[] input, int cursor) {
        int memberCount = unsignedShort(input, cursor);
        cursor += 2;
        for (int member = 0; member < memberCount; member++) {
            int attributeCount = unsignedShort(input, cursor + 6);
            cursor += 8;
            for (int attribute = 0; attribute < attributeCount; attribute++) {
                cursor += 6 + unsignedInt(input, cursor + 2);
            }
        }
        return cursor;
    }

    /** Returns the encoded length of one bytecode instruction within the method code range. */
    private static int instructionLength(byte[] code, int position, int codeEnd) {
        int opcode = code[position] & 0xff;
        if (opcode == 0xaa) { // tableswitch
            int aligned = (position + 4) & ~3;
            int low = signedInt(code, aligned + 4);
            int high = signedInt(code, aligned + 8);
            return aligned - position + 12 + ((high - low + 1) * 4);
        }
        if (opcode == 0xab) { // lookupswitch
            int aligned = (position + 4) & ~3;
            int pairs = signedInt(code, aligned + 4);
            return aligned - position + 8 + (pairs * 8);
        }
        if (opcode == 0xc4) return (code[position + 1] & 0xff) == 0x84 ? 6 : 4; // wide
        int length =
                switch (opcode) {
                    case 0x10,
                            0x12,
                            0x15,
                            0x16,
                            0x17,
                            0x18,
                            0x19,
                            0x36,
                            0x37,
                            0x38,
                            0x39,
                            0x3a,
                            0xa9,
                            0xbc ->
                            2;
                    case 0x11,
                            0x13,
                            0x14,
                            0x84,
                            0x99,
                            0x9a,
                            0x9b,
                            0x9c,
                            0x9d,
                            0x9e,
                            0x9f,
                            0xa0,
                            0xa1,
                            0xa2,
                            0xa3,
                            0xa4,
                            0xa5,
                            0xa6,
                            0xa7,
                            0xa8,
                            0xb2,
                            0xb3,
                            0xb4,
                            0xb5,
                            0xb6,
                            0xb7,
                            0xb8,
                            0xbb,
                            0xbd,
                            0xc0,
                            0xc1,
                            0xc6,
                            0xc7 ->
                            3;
                    case 0xb9, 0xba, 0xc8, 0xc9 -> 5;
                    case 0xc5 -> 4;
                    default -> 1;
                };
        if (position + length > codeEnd)
            throw new IllegalArgumentException("truncated bytecode instruction");
        return length;
    }

    /** Checks whether a constant-pool method reference names the allocation call to intercept. */
    private static boolean isAllocationMethod(
            int classIndex,
            int nameAndTypeIndex,
            int[] tags,
            int[] first,
            int[] second,
            String[] utf8) {
        if (tags[classIndex] != 7 || !ORIGINAL_OWNER.equals(utf8[first[classIndex]])) return false;
        if (tags[nameAndTypeIndex] != 12) return false;
        return "allocate".equals(utf8[first[nameAndTypeIndex]])
                && "(I)Ljava/nio/ByteBuffer;".equals(utf8[second[nameAndTypeIndex]]);
    }

    /** Reads an unsigned two-byte class-file value. */
    private static int unsignedShort(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xff) << 8) | (bytes[offset + 1] & 0xff);
    }

    /** Reads an unsigned four-byte class-file value. */
    private static int unsignedInt(byte[] bytes, int offset) {
        return signedInt(bytes, offset);
    }

    /** Reads a signed four-byte class-file value. */
    private static int signedInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xff) << 24)
                | ((bytes[offset + 1] & 0xff) << 16)
                | ((bytes[offset + 2] & 0xff) << 8)
                | (bytes[offset + 3] & 0xff);
    }

    /** Writes a two-byte unsigned value in class-file byte order. */
    private static void writeU2(ByteArrayOutputStream output, int value) {
        output.write((value >>> 8) & 0xff);
        output.write(value & 0xff);
    }

    /**
     * Stores the synchronized one-shot allocation-failure state shared by the agent and
     * transformer.
     */
    private static final class FailureState {
        private boolean armed;
        private boolean consumed;
    }

    /**
     * Transforms loaded class files to replace the selected allocation call for deterministic
     * failure tests.
     */
    private static final class Transformer implements ClassFileTransformer {
        /** Transforms matching class bytes and leaves unrelated classes unchanged. */
        @Override
        public byte[] transform(
                ClassLoader loader,
                String className,
                Class<?> classBeingRedefined,
                ProtectionDomain protectionDomain,
                byte[] classfileBuffer) {
            if (!TARGET.equals(className)) return null;
            try {
                return replaceCopyOfAllocation(classfileBuffer);
            } catch (RuntimeException failure) {
                throw new IllegalStateException("could not instrument ByteChunk.copyOf", failure);
            }
        }
    }
}
