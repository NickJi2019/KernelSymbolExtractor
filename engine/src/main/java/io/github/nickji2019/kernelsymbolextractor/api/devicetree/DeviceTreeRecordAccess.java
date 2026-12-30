package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import java.nio.ByteBuffer;

/** Transfers exclusive payload storage to immutable scan events.
     * @hidden
     */
@InternalEngineApi
public final class DeviceTreeRecordAccess {
    private DeviceTreeRecordAccess() {}
    /** Relinquishes every writable alias of bytes.
     * @param path device-tree node path
     * @param name property name
     * @param offset byte offset within the property
     * @param bytes exclusively owned payload window
     * @return property chunk retaining the supplied storage
     * @hidden
     */
    public static DeviceTreeRecord.PropertyChunk property(String path, String name, UInt64 offset, ByteBuffer bytes) {
        return new DeviceTreeRecord.PropertyChunk(path, name, offset, bytes, true);
    }
    /** Relinquishes every writable alias of bytes.
     * @param path device-tree node path
     * @param index register tuple index
     * @param offset byte offset within the tuple
     * @param bytes exclusively owned payload window
     * @return register tuple chunk retaining the supplied storage
     * @hidden
     */
    public static DeviceTreeRecord.RegTupleChunk reg(String path, UInt64 index, UInt64 offset, ByteBuffer bytes) {
        return new DeviceTreeRecord.RegTupleChunk(path, index, offset, bytes, true);
    }
}
