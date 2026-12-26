/*
 * Defines records emitted while traversing device-tree nodes and properties.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;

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
     *
     * @param path device-tree node path
     * @param name identifier
     * @param propertyOffset property byte offset
     * @param bytes byte chunk to deliver
     */
    record PropertyChunk(String path, String name, UInt64 propertyOffset, ByteChunk bytes)
            implements DeviceTreeRecord {
        /** Requires a valid property path, name, offset, and byte chunk. */
        public PropertyChunk {
            ModelSupport.require(path, "path");
            ModelSupport.require(name, "name");
            ModelSupport.require(propertyOffset, "propertyOffset");
            ModelSupport.require(bytes, "bytes");
        }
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
     *
     * @param path device-tree node path
     * @param tupleIndex tuple index
     * @param tupleOffset tuple byte offset
     * @param bytes byte chunk to deliver
     */
    record RegTupleChunk(String path, UInt64 tupleIndex, UInt64 tupleOffset, ByteChunk bytes)
            implements DeviceTreeRecord {
        /** Requires valid tuple coordinates and byte data. */
        public RegTupleChunk {
            ModelSupport.require(path, "path");
            ModelSupport.require(tupleIndex, "tupleIndex");
            ModelSupport.require(tupleOffset, "tupleOffset");
            ModelSupport.require(bytes, "bytes");
        }
    }
}
