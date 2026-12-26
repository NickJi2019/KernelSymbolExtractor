/*
 * Describes the observable shape of a layout when a full type is unavailable.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** One shallow node in a streamed BTF layout; children arrive as later records. */
public sealed interface LayoutShape
        permits LayoutShape.Struct,
                LayoutShape.Array,
                LayoutShape.Integer,
                LayoutShape.Pointer,
                LayoutShape.Unsupported {
    /** The largest unsigned 32-bit value, used as the layout model's bound. */
    long U32_MAX = 0xffff_ffffL;

    /** Rejects a missing or invalid layout-shape field with a model-construction error. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /**
     * Describes a structure's name, byte size, and member count.
     *
     * @param name structure name
     * @param byteSize structure size in bytes
     * @param memberCount member count
     */
    record Struct(String name, UInt64 byteSize, int memberCount) implements LayoutShape {
        /** Validates the name, size, and nonnegative member count. */
        public Struct {
            if (name == null
                    || byteSize == null
                    || Long.compareUnsigned(byteSize.toBits(), U32_MAX) > 0
                    || memberCount < 0
                    || memberCount > 65535) invalid("struct");
        }
    }

    /**
     * Describes an array by its element count.
     *
     * @param count element count
     */
    record Array(UInt64 count) implements LayoutShape {
        /** Requires a non-null count. */
        public Array {
            if (count == null || Long.compareUnsigned(count.toBits(), U32_MAX) > 0)
                invalid("count");
        }
    }

    /**
     * Describes an integer by width and signedness.
     *
     * @param widthBits integer width in bits
     * @param signed whether the integer is signed
     */
    record Integer(int widthBits, boolean signed) implements LayoutShape {
        /** Requires a positive integer width. */
        public Integer {
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                invalid("widthBits");
        }
    }

    /** Marks a value as a pointer in a layout shape. */
    record Pointer() implements LayoutShape {}

    /**
     * Marks a layout shape as unsupported with a stable reason code.
     *
     * @param reason reason code
     */
    record Unsupported(StableCode reason) implements LayoutShape {
        /** Requires a stable unsupported-reason code. */
        public Unsupported {
            if (reason == null) invalid("reason");
        }
    }
}
