/*
 * Owns immutable BTF bytes and provides read-only access to them.
 */

package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.nio.ByteBuffer;

/** An owned BTF byte table, independent of its original read lease. */
public final class BtfData {
    /** Largest table length representable by this ByteBuffer-backed value. */
    public static final int MAX_BYTES = Integer.MAX_VALUE;

    private final ByteBuffer bytes;

    /** Takes ownership of the supplied byte buffer without exposing mutable access. */
    private BtfData(ByteBuffer bytes) {
        this.bytes = bytes;
    }

    /** Creates BTF data from a buffer whose ownership is transferred to this value. */
    static BtfData fromOwnedBuffer(ByteBuffer owned) {
        ByteBuffer input = ModelSupport.require(owned, "owned").duplicate();
        if (input.isReadOnly() || input.position() != 0 || input.remaining() < 1) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "owned");
        }
        return new BtfData(input.asReadOnlyBuffer());
    }

    /**
     * Copies the input's remaining window; the caller keeps it stable during this call.
     *
     * @param window buffer window
     * @return independent BTF data copy of the buffer window
     */
    public static BtfData copyOf(ByteBuffer window) {
        ByteBuffer input = ModelSupport.require(window, "window").duplicate();
        int length = input.remaining();
        if (length < 1 || length > MAX_BYTES) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "window");
        }
        ByteBuffer owned = ByteBuffer.allocate(length);
        owned.put(input);
        owned.flip();
        return new BtfData(owned.asReadOnlyBuffer());
    }

    /**
     * Returns the number of BTF bytes.
     *
     * @return number of bytes in the BTF data
     */
    public int size() {
        return bytes.remaining();
    }

    /**
     * Returns a read-only buffer view positioned at the beginning of the BTF data.
     *
     * @return read-only buffer over the BTF data
     */
    public ByteBuffer asReadOnlyBuffer() {
        return bytes.asReadOnlyBuffer();
    }
}
