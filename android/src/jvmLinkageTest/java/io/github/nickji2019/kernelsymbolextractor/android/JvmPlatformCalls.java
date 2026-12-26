/*
 * Provides JVM-callable shims for platform methods used by Android production code.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import java.nio.ByteBuffer;

/** Compiled against Java 17 so these call sites use the same descriptors as the JVM engine. */
final class JvmPlatformCalls {
    /** Prevents instantiation of this test-only utility class. */
    private JvmPlatformCalls() {}

    /** Calls the platform buffer flip operation through the JVM linkage shim. */
    static ByteBuffer flip(ByteBuffer buffer) {
        return buffer.flip();
    }

    /** Calls the platform buffer position operation through the JVM linkage shim. */
    static ByteBuffer position(ByteBuffer buffer, int position) {
        return buffer.position(position);
    }

    /** Calls the platform buffer limit operation through the JVM linkage shim. */
    static ByteBuffer limit(ByteBuffer buffer, int limit) {
        return buffer.limit(limit);
    }

    /** Calls the platform string-builder capacity operation through the JVM linkage shim. */
    static int capacity(StringBuilder text) {
        return text.capacity();
    }
}
