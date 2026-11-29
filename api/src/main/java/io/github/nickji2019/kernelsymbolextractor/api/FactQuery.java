package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** A caller-named fact independent of the source used to establish it. */
public sealed interface FactQuery<T extends FactValue> permits FactQuery.MemberOffset,
        FactQuery.TypeSize, FactQuery.StructLayout, FactQuery.EnumValue, FactQuery.SymbolLookup,
        FactQuery.SymbolNeighbor, FactQuery.InitializedObject {
    String key();
    Class<T> valueClass();

    record MemberOffset(String key, String typeName, List<String> memberPath,
            VerificationPolicy verification) implements FactQuery<FactValue.OffsetValue> {
        public MemberOffset {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireString(typeName, "typeName");
            memberPath = ModelSupport.copyList(memberPath, "memberPath");
            if (memberPath.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
            memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.OffsetValue> valueClass() { return FactValue.OffsetValue.class; }
    }

    record TypeSize(String key, String typeName,
            VerificationPolicy verification) implements FactQuery<FactValue.OffsetValue> {
        public TypeSize {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.OffsetValue> valueClass() { return FactValue.OffsetValue.class; }
    }

    record StructLayout(String key, String typeName,
            VerificationPolicy verification) implements FactQuery<FactValue.StructLayoutValue> {
        public StructLayout {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.StructLayoutValue> valueClass() {
            return FactValue.StructLayoutValue.class;
        }
    }

    record EnumValue(String key, String typeName, String memberName,
            VerificationPolicy verification) implements FactQuery<FactValue.SignedValue> {
        public EnumValue {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.requireString(memberName, "memberName");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.SignedValue> valueClass() { return FactValue.SignedValue.class; }
    }

    record SymbolLookup(String key, String symbolName, AddressSpace addressSpace,
            SymbolFilter filter,
            VerificationPolicy verification) implements FactQuery<FactValue.AddressValue> {
        public SymbolLookup(String key, String symbolName, AddressSpace addressSpace,
                VerificationPolicy verification) {
            this(key, symbolName, addressSpace, SymbolFilter.any(), verification);
        }
        public SymbolLookup {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireSymbolText(symbolName, "symbolName");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(filter, "filter");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.AddressValue> valueClass() { return FactValue.AddressValue.class; }
    }

    record SymbolNeighbor(String key, UInt64 target, AddressSpace addressSpace,
            SymbolNeighborDirection direction, SymbolFilter filter,
            VerificationPolicy verification) implements FactQuery<FactValue.SymbolNeighborValue> {
        public SymbolNeighbor {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.require(target, "target");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.SymbolNeighborValue> valueClass() {
            return FactValue.SymbolNeighborValue.class;
        }
    }

    record InitializedObject(String key, String symbolName, String typeName,
            VerificationPolicy verification) implements FactQuery<FactValue.InitializedObjectValue> {
        public InitializedObject {
            ModelSupport.requireFactKey(key, "key");
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }
        @Override public Class<FactValue.InitializedObjectValue> valueClass() {
            return FactValue.InitializedObjectValue.class;
        }
    }
}
