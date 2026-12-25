package io.github.nickji2019.kernelsymbolextractor.android;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import java.nio.ByteBuffer;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class JvmPlatformLinkageTest {
    @Test public void flipPreservesTheCopiedWindow() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        buffer.putInt(0x12345678);
        assertSame(buffer, JvmPlatformCalls.flip(buffer));
        assertEquals(0, buffer.position());
        assertEquals(4, buffer.limit());

        ByteBuffer window = buffer.asReadOnlyBuffer();
        ByteChunk copy = ByteChunk.copyOf(window);
        buffer.putInt(0, 0);
        assertEquals(0, window.position());
        assertEquals(4, window.limit());
        assertEquals(4, copy.size());
        assertEquals(0x12345678, copy.asReadOnlyBuffer().getInt());
    }

    @Test public void positionReturnsTheSameBuffer() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        assertSame(buffer, JvmPlatformCalls.position(buffer, 3));
        assertEquals(3, buffer.position());
        assertEquals(5, buffer.remaining());
    }

    @Test public void limitClampsThePosition() {
        ByteBuffer buffer = ByteBuffer.allocate(8);
        buffer.putInt(1);
        assertSame(buffer, JvmPlatformCalls.limit(buffer, 2));
        assertEquals(2, buffer.limit());
        assertEquals(2, buffer.position());
    }

    @Test public void capacityCoversAppendedText() {
        StringBuilder text = new StringBuilder(2);
        assertEquals(2, JvmPlatformCalls.capacity(text));
        text.append("abc");
        assertTrue(JvmPlatformCalls.capacity(text) >= text.length());
    }
}
