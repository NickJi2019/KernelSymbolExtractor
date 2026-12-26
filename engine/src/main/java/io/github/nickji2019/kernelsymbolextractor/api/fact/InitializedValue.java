package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Static bytes interpreted only under their BTF layout.
 */
public sealed interface InitializedValue permits InitializedValue.IntegerValue,
        InitializedValue.PointerValue, InitializedValue.ArrayValue, InitializedValue.StructValue {
    record IntegerValue(UInt64 bits, int widthBits, boolean signed) implements InitializedValue {
        public IntegerValue {
            ModelSupport.require(bits, "bits");
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "widthBits");
            if (widthBits < 64 && (bits.toBits() >>> widthBits) != 0)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "bits");
        }
    }

    record PointerValue(UInt64 bits, AddressSpace space) implements InitializedValue {
        public PointerValue {
            ModelSupport.require(bits, "bits");
            if (space != AddressSpace.STATIC_VIRTUAL)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "space");
        }
    }

    record ArrayValue(LayoutType elementType, List<InitializedValue> elements) implements InitializedValue {
        public ArrayValue {
            ModelSupport.require(elementType, "elementType");
            elements = ModelSupport.copyList(elements, "elements");
            for (InitializedValue element : elements) {
                if (elementType instanceof LayoutType.IntegerType integer &&
                        (!(element instanceof IntegerValue value) || value.widthBits() != integer.widthBits()
                                || value.signed() != integer.signed()))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "elements");
                if (elementType instanceof LayoutType.PointerType && !(element instanceof PointerValue))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "elements");
            }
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

    record StructValue(String typeName, UInt64 byteSize, List<MemberResult> members) implements InitializedValue {
        public StructValue {
            ModelSupport.requireString(typeName, "typeName");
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
}
