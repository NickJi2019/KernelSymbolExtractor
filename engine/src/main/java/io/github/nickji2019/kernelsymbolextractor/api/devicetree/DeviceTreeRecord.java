/*
 * Defines records emitted while traversing device-tree nodes and properties.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;


/** One immutable node, property, or raw reg-tuple event in a tentative scan. */
public sealed interface DeviceTreeRecord
        permits DeviceTreeRecord.Node,
                DeviceTreeRecord.PropertyBegin,
                DeviceTreeRecord.PropertyChunk,
                DeviceTreeRecord.RegTupleBegin,
                DeviceTreeRecord.RegTupleChunk,
                DeviceTreeRecord.RegTupleUnavailable {

    /**
     * Marks the beginning of a node at its path and source location.
     *
     * @param path device-tree node path
     * @param location source location
     */
    record Node(String path, DeviceTreeLocation location) implements DeviceTreeRecord {
        /** Requires a valid node path and location. */
        public Node {
            ModelSupport.require(path, "path");
            ModelSupport.require(location, "location");
        }
    }

    /**
     * Marks the start and declared byte length of a property value.
     *
     * @param path device-tree node path
     * @param name identifier
     * @param byteLength byte length
     * @param location source location
     */
    record PropertyBegin(String path, String name, UInt64 byteLength, DeviceTreeLocation location)
            implements DeviceTreeRecord {
        /** Requires a valid path, property name, length, and location. */
        public PropertyBegin {
            ModelSupport.require(path, "path");
            ModelSupport.require(name, "name");
            ModelSupport.require(byteLength, "byteLength");
            ModelSupport.require(location, "location");
        }
    }

    /**
     * Carries a bounded chunk of bytes from a property value.
     */
    final class PropertyChunk implements DeviceTreeRecord {
        private final String path;
        private final String name;
        private final UInt64 propertyOffset;
        private final ByteBuffer bytes;

        /**
         * Copies the remaining bytes; later changes to the input cannot change this event.
         * @param path device-tree node path
         * @param name property name
         * @param propertyOffset byte offset within the property
         * @param bytes payload window to snapshot
         */
        public PropertyChunk(String path, String name, UInt64 propertyOffset, ByteBuffer bytes) { this(path, name, propertyOffset, bytes, false); }
        PropertyChunk(String path, String name, UInt64 propertyOffset, ByteBuffer bytes, boolean owned) {
            this.path = ModelSupport.require(path, "path");
            this.name = ModelSupport.require(name, "name");
            this.propertyOffset = ModelSupport.require(propertyOffset, "propertyOffset");
            this.bytes = owned ? ModelSupport.readOnlyBytes(bytes, io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource.MAX_READ_BYTES) : ModelSupport.copyBytes(bytes);
        }
        /** {@return device-tree node path} */
        public String path() { return path; }
        /** {@return property name} */
        public String name() { return name; }
        /** {@return byte offset within the property} */
        public UInt64 propertyOffset() { return propertyOffset; }
        /** {@return fresh read-only cursor over the independent payload bytes} */
        public ByteBuffer bytes() { return bytes.asReadOnlyBuffer(); }
        @Override public boolean equals(Object other) { return this == other || other instanceof PropertyChunk that && path.equals(that.path) && name.equals(that.name) && propertyOffset.equals(that.propertyOffset) && bytes.equals(that.bytes); }
        @Override public int hashCode() { return java.util.Objects.hash(path, name, propertyOffset, bytes); }
        @Override public String toString() { return "PropertyChunk[byteCount=" + bytes.remaining() + "]"; }
    }

    /**
     * Marks a register tuple with cell counts, length, and source location.
     *
     * @param path device-tree node path
     * @param tupleIndex tuple index
     * @param addressCells address cell count
     * @param sizeCells size cell count
     * @param byteLength byte length
     * @param location source location
     */
    record RegTupleBegin(
            String path,
            UInt64 tupleIndex,
            long addressCells,
            long sizeCells,
            UInt64 byteLength,
            DeviceTreeLocation location)
            implements DeviceTreeRecord {
        /** Requires valid tuple metadata and a source location. */
        public RegTupleBegin {
            ModelSupport.require(path, "path");
            ModelSupport.require(tupleIndex, "tupleIndex");
            ModelSupport.require(byteLength, "byteLength");
            ModelSupport.require(location, "location");
            if (addressCells < 0
                    || addressCells > 0xffff_ffffL
                    || sizeCells < 0
                    || sizeCells > 0xffff_ffffL)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "cells");
        }
    }

    /**
     * The raw reg property is available, but its bytes cannot be split into tuples.
     *
     * @param path device-tree node path
     * @param reason reason code
     * @param location source location
     */
    record RegTupleUnavailable(String path, StableCode reason, DeviceTreeLocation location)
            implements DeviceTreeRecord {
        /**
         * Reports that register-tuple data cannot be decoded, with its source location and reason.
         */
        public RegTupleUnavailable {
            ModelSupport.require(path, "path");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(location, "location");
            if (!java.util.Set.of("fdt.reg.tuple", "fdt.reg.zero_stride", "fdt.cells.encoding")
                    .contains(reason.value()))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "reason");
        }
    }

    /**
     * Carries a bounded chunk of one register tuple's bytes.
     */
    final class RegTupleChunk implements DeviceTreeRecord {
        private final String path;
        private final UInt64 tupleIndex;
        private final UInt64 tupleOffset;
        private final ByteBuffer bytes;

        /**
         * Copies the remaining bytes; later changes to the input cannot change this event.
         * @param path device-tree node path
         * @param tupleIndex register tuple index
         * @param tupleOffset byte offset within the tuple
         * @param bytes payload window to snapshot
         */
        public RegTupleChunk(String path, UInt64 tupleIndex, UInt64 tupleOffset, ByteBuffer bytes) { this(path, tupleIndex, tupleOffset, bytes, false); }
        RegTupleChunk(String path, UInt64 tupleIndex, UInt64 tupleOffset, ByteBuffer bytes, boolean owned) {
            this.path = ModelSupport.require(path, "path");
            this.tupleIndex = ModelSupport.require(tupleIndex, "tupleIndex");
            this.tupleOffset = ModelSupport.require(tupleOffset, "tupleOffset");
            this.bytes = owned ? ModelSupport.readOnlyBytes(bytes, io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource.MAX_READ_BYTES) : ModelSupport.copyBytes(bytes);
        }
        /** {@return device-tree node path} */
        public String path() { return path; }
        /** {@return register tuple index} */
        public UInt64 tupleIndex() { return tupleIndex; }
        /** {@return byte offset within the tuple} */
        public UInt64 tupleOffset() { return tupleOffset; }
        /** {@return fresh read-only cursor over the independent payload bytes} */
        public ByteBuffer bytes() { return bytes.asReadOnlyBuffer(); }
        @Override public boolean equals(Object other) { return this == other || other instanceof RegTupleChunk that && path.equals(that.path) && tupleIndex.equals(that.tupleIndex) && tupleOffset.equals(that.tupleOffset) && bytes.equals(that.bytes); }
        @Override public int hashCode() { return java.util.Objects.hash(path, tupleIndex, tupleOffset, bytes); }
        @Override public String toString() { return "RegTupleChunk[byteCount=" + bytes.remaining() + "]"; }
    }
}
