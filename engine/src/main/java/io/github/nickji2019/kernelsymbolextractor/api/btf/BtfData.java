package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.nio.ByteBuffer;

/**
 * An owned BTF byte table, independent of its original read lease.
 */
public final class BtfData {
    /**
     * Largest table length representable by this ByteBuffer-backed value.
     */
    public static final int MAX_BYTES = Integer.MAX_VALUE;
    private final ByteBuffer bytes;

    private BtfData(ByteBuffer bytes) {
        this.bytes = bytes;
    }

    static BtfData fromOwnedBuffer(ByteBuffer owned) {
        ByteBuffer input = ModelSupport.require(owned, "owned").duplicate();
        if (input.isReadOnly() || input.position() != 0 || input.remaining() < 1) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "owned");
        }
        return new BtfData(input.asReadOnlyBuffer());
    }

    /**
     * Copies the input's remaining window; the caller keeps it stable during this call.
     */
    public static BtfData copyOf(ByteBuffer window) {
        ByteBuffer input = ModelSupport.require(window, "window").duplicate();
        int length = input.remaining();
        if (length < 1 || length > MAX_BYTES) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "window");
        }
        ByteBuffer owned = ByteBuffer.allocate(length);
        owned.put(input);
        owned.flip();
        return new BtfData(owned.asReadOnlyBuffer());
    }

    public int size() {
        return bytes.remaining();
    }

    public ByteBuffer asReadOnlyBuffer() {
        return bytes.asReadOnlyBuffer();
    }

}
