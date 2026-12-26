package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * BTF-declared member shape, with unsupported shapes retained explicitly.
 */
public sealed interface LayoutType permits LayoutType.IntegerType, LayoutType.PointerType,
        LayoutType.ArrayType, LayoutType.StructType, LayoutType.UnsupportedType {
    record IntegerType(int widthBits, boolean signed) implements LayoutType {
        public IntegerType {
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "widthBits");
        }
    }

    record PointerType() implements LayoutType {
    }

    record ArrayType(LayoutType elementType, int count) implements LayoutType {
        public ArrayType {
            ModelSupport.require(elementType, "elementType");
            if (count < 0) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "count");
        }

        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {
            });
        }
    }

    record StructType(String name, UInt64 byteSize, List<LayoutMember> members) implements LayoutType {
        public StructType {
            ModelSupport.requireString(name, "name");
            ModelSupport.require(byteSize, "byteSize");
            members = ModelSupport.copyList(members, "members");
        }

        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {
            });
        }
    }

    record UnsupportedType(String reason) implements LayoutType {
        public UnsupportedType {
            ModelSupport.requireString(reason, "reason");
        }
    }
}
