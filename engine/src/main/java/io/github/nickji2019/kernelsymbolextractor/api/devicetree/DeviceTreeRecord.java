package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;

/**
 * One immutable node, property, or raw reg-tuple event in a tentative scan.
 */
public sealed interface DeviceTreeRecord permits DeviceTreeRecord.Node,
        DeviceTreeRecord.PropertyBegin, DeviceTreeRecord.PropertyChunk,
        DeviceTreeRecord.RegTupleBegin, DeviceTreeRecord.RegTupleChunk,
        DeviceTreeRecord.RegTupleUnavailable {

    record Node(String path, DeviceTreeLocation location) implements DeviceTreeRecord {
        public Node {
            ModelSupport.require(path, "path");
            ModelSupport.require(location, "location");
        }
    }

    record PropertyBegin(String path, String name, UInt64 byteLength,
                         DeviceTreeLocation location) implements DeviceTreeRecord {
        public PropertyBegin {
            ModelSupport.require(path, "path");
            ModelSupport.require(name, "name");
            ModelSupport.require(byteLength, "byteLength");
            ModelSupport.require(location, "location");
        }
    }

    record PropertyChunk(String path, String name, UInt64 propertyOffset,
                         ByteChunk bytes) implements DeviceTreeRecord {
        public PropertyChunk {
            ModelSupport.require(path, "path");
            ModelSupport.require(name, "name");
            ModelSupport.require(propertyOffset, "propertyOffset");
            ModelSupport.require(bytes, "bytes");
        }
    }

    record RegTupleBegin(String path, UInt64 tupleIndex, long addressCells, long sizeCells,
                         UInt64 byteLength, DeviceTreeLocation location) implements DeviceTreeRecord {
        public RegTupleBegin {
            ModelSupport.require(path, "path");
            ModelSupport.require(tupleIndex, "tupleIndex");
            ModelSupport.require(byteLength, "byteLength");
            ModelSupport.require(location, "location");
            if (addressCells < 0 || addressCells > 0xffff_ffffL || sizeCells < 0 || sizeCells > 0xffff_ffffL)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "cells");
        }
    }

    /**
     * The raw reg property is available, but its bytes cannot be split into tuples.
     */
    record RegTupleUnavailable(String path, StableCode reason,
                               DeviceTreeLocation location) implements DeviceTreeRecord {
        public RegTupleUnavailable {
            ModelSupport.require(path, "path");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(location, "location");
            if (!java.util.Set.of("fdt.reg.tuple", "fdt.reg.zero_stride", "fdt.cells.encoding")
                    .contains(reason.value()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "reason");
        }
    }

    record RegTupleChunk(String path, UInt64 tupleIndex, UInt64 tupleOffset,
                         ByteChunk bytes) implements DeviceTreeRecord {
        public RegTupleChunk {
            ModelSupport.require(path, "path");
            ModelSupport.require(tupleIndex, "tupleIndex");
            ModelSupport.require(tupleOffset, "tupleOffset");
            ModelSupport.require(bytes, "bytes");
        }
    }
}
