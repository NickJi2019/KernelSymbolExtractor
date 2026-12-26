package io.github.nickji2019.kernelsymbolextractor.android;

import java.nio.ByteBuffer;

/**
 * Compiled against Java 17 so these call sites use the same descriptors as the JVM engine.
 */
final class JvmPlatformCalls {
    private JvmPlatformCalls() {
    }

    static ByteBuffer flip(ByteBuffer buffer) {
        return buffer.flip();
    }

    static ByteBuffer position(ByteBuffer buffer, int position) {
        return buffer.position(position);
    }

    static ByteBuffer limit(ByteBuffer buffer, int limit) {
        return buffer.limit(limit);
    }

    static int capacity(StringBuilder text) {
        return text.capacity();
    }
}
