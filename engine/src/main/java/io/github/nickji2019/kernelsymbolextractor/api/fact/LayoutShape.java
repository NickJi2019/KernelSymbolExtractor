package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/**
 * One shallow node in a streamed BTF layout; children arrive as later records.
 */
public sealed interface LayoutShape permits LayoutShape.Struct, LayoutShape.Array,
        LayoutShape.Integer, LayoutShape.Pointer, LayoutShape.Unsupported {
    long U32_MAX = 0xffff_ffffL;

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    record Struct(String name, UInt64 byteSize, int memberCount) implements LayoutShape {
        public Struct {
            if (name == null || byteSize == null || Long.compareUnsigned(byteSize.toBits(), U32_MAX) > 0
                    || memberCount < 0 || memberCount > 65535) invalid("struct");
        }
    }

    record Array(UInt64 count) implements LayoutShape {
        public Array {
            if (count == null || Long.compareUnsigned(count.toBits(), U32_MAX) > 0) invalid("count");
        }
    }

    record Integer(int widthBits, boolean signed) implements LayoutShape {
        public Integer {
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                invalid("widthBits");
        }
    }

    record Pointer() implements LayoutShape {
    }

    record Unsupported(StableCode reason) implements LayoutShape {
        public Unsupported {
            if (reason == null) invalid("reason");
        }
    }
}
