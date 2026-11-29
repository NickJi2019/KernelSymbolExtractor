package io.github.nickji2019.kernelsymbolextractor.api;

import java.nio.ByteBuffer;

/** An owned BTF byte table, independent of its original read lease. */
public final class BtfData {
    public static final int MAX_BYTES = 134_217_728;
    private final ByteBuffer bytes;

    private BtfData(ByteBuffer bytes) { this.bytes = bytes; }

    /** Copies the input's remaining window; the caller keeps it stable during this call. */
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

    public int size() { return bytes.remaining(); }
    public ByteBuffer asReadOnlyBuffer() { return bytes.asReadOnlyBuffer(); }

}
