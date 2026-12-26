package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Location of an observation in a source view, with direct leaf provenance where needed.
 */
public sealed interface EvidenceLocation permits EvidenceLocation.ArtifactByteRange,
        EvidenceLocation.FunctionOffset, EvidenceLocation.LiveRecord, EvidenceLocation.Derived,
        EvidenceLocation.InitializedObject, EvidenceLocation.ViewAndLeaf {
    private static boolean containsSource(ViewProvenance provenance, SourceAttempt source) {
        if (provenance instanceof ViewProvenance.SingleSourcePath path)
            return path.source() == source;
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) provenance;
        for (ViewProvenance.Contribution contribution : composite.contributions())
            if (contribution.source().isPresent() && contribution.source().get() == source
                    || containsSource(contribution.inputProvenance(), source)) return true;
        return false;
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    record ViewAndLeaf(EvidenceLocation viewLocation, EvidenceLocation leafLocation,
                       ViewProvenance provenance, SourceAttempt source) implements EvidenceLocation {
        public ViewAndLeaf {
            ModelSupport.require(viewLocation, "viewLocation");
            ModelSupport.require(leafLocation, "leafLocation");
            ModelSupport.require(provenance, "provenance");
            ModelSupport.require(source, "source");
            if (viewLocation instanceof ViewAndLeaf || leafLocation instanceof ViewAndLeaf
                    || !(provenance.terminal() instanceof ViewTerminal.Completed)
                    || !containsSource(provenance, source)) invalid("provenance");
            validateRange(viewLocation, "viewLocation");
            validateRange(leafLocation, "leafLocation");
        }

        private static void validateRange(EvidenceLocation location, String field) {
            if (location instanceof ArtifactByteRange range) {
                java.math.BigInteger end = new java.math.BigInteger(range.offset().toUnsignedString())
                        .add(new java.math.BigInteger(range.length().toUnsignedString()));
                if (end.compareTo(java.math.BigInteger.ONE.shiftLeft(64).subtract(java.math.BigInteger.ONE)) > 0)
                    invalid(field);
            }
        }
    }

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
            if (byteLength < 1) invalid("byteLength");
        }
    }

    record LiveRecord(UInt64 recordIndex) implements EvidenceLocation {
        public LiveRecord {
            ModelSupport.require(recordIndex, "recordIndex");
        }
    }

    record Derived(String key) implements EvidenceLocation {
        public Derived {
            ModelSupport.requireFactKey(key, "key");
        }
    }
}
