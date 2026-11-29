package io.github.nickji2019.kernelsymbolextractor.api;

/** Location relative to the containing SourceReport and its conversion steps. */
public sealed interface EvidenceLocation permits EvidenceLocation.ArtifactByteRange,
        EvidenceLocation.FunctionOffset, EvidenceLocation.LiveRecord, EvidenceLocation.Derived,
        EvidenceLocation.InitializedObject {
    record InitializedObject(String symbolName, String typeName, UInt64 symbolTextOffset,
            UInt64 textImageOffset, UInt64 imageByteOffset, UInt64 effectiveImageByteCount,
            UInt64 objectByteSize) implements EvidenceLocation {
        public InitializedObject {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(symbolTextOffset, "symbolTextOffset");
            ModelSupport.require(textImageOffset, "textImageOffset");
            ModelSupport.require(imageByteOffset, "imageByteOffset");
            ModelSupport.require(effectiveImageByteCount, "effectiveImageByteCount");
            ModelSupport.require(objectByteSize, "objectByteSize");
        }
    }
    record ArtifactByteRange(UInt64 offset, UInt64 length) implements EvidenceLocation {
        public ArtifactByteRange {
            ModelSupport.require(offset, "offset");
            ModelSupport.require(length, "length");
        }
    }
    record FunctionOffset(String symbolName, UInt64 functionStart, AddressSpace addressSpace,
            UInt64 instructionOffset, int byteLength) implements EvidenceLocation {
        public FunctionOffset {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.require(functionStart, "functionStart");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(instructionOffset, "instructionOffset");
            if (byteLength < 1) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "byteLength");
        }
    }
    record LiveRecord(UInt64 recordIndex) implements EvidenceLocation {
        public LiveRecord { ModelSupport.require(recordIndex, "recordIndex"); }
    }
    record Derived(String key) implements EvidenceLocation {
        public Derived { ModelSupport.requireFactKey(key, "key"); }
    }
}
