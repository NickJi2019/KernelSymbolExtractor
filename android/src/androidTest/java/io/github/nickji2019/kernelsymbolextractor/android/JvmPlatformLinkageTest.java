/*
 * Exercises JVM platform-call linkage from the Android test runtime.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;


import static org.junit.Assert.*;

/** Runs linkage checks for platform methods rewritten for JVM tests. */
@RunWith(AndroidJUnit4.class)
public final class JvmPlatformLinkageTest {
    /** Checks that flipping a buffer retains the copied window contents. */
    @Test
    public void flipPreservesTheCopiedWindow() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        buffer.putInt(0x12345678);
        assertSame(buffer, JvmPlatformCalls.flip(buffer));
        assertEquals(0, buffer.position());
        assertEquals(4, buffer.limit());

        ByteBuffer window = buffer.asReadOnlyBuffer();
        ByteBuffer copy = ModelSupport.copyBytes(window);
        buffer.putInt(0, 0);
        assertEquals(0, window.position());
        assertEquals(4, window.limit());
        assertEquals(4, copy.remaining());
        assertEquals(0x12345678, copy.asReadOnlyBuffer().getInt());
    }

    /** Checks that the position wrapper returns the same buffer instance. */
    @Test
    public void positionReturnsTheSameBuffer() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        assertSame(buffer, JvmPlatformCalls.position(buffer, 3));
        assertEquals(3, buffer.position());
        assertEquals(5, buffer.remaining());
    }

    /** Checks that lowering the limit clamps the current position. */
    @Test
    public void limitClampsThePosition() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        buffer.putInt(1);
        assertSame(buffer, JvmPlatformCalls.limit(buffer, 2));
        assertEquals(2, buffer.limit());
        assertEquals(2, buffer.position());
    }

    /** Checks that the capacity wrapper accounts for appended builder text. */
    @Test
    public void capacityCoversAppendedText() {
        StringBuilder text = new StringBuilder(2);
        assertEquals(2, JvmPlatformCalls.capacity(text));
        text.append("abc");
        assertTrue(JvmPlatformCalls.capacity(text) >= text.length());
    }
}
