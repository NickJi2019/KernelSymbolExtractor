/*
 * Describes where evidence was found, including source, image, view, or derived locations.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Location of an observation in a source view, with direct leaf provenance where needed. */
public sealed interface EvidenceLocation
        permits EvidenceLocation.ArtifactByteRange,
                EvidenceLocation.FunctionOffset,
                EvidenceLocation.LiveRecord,
                EvidenceLocation.Derived,
                EvidenceLocation.InitializedObject,
                EvidenceLocation.ViewAndLeaf {
    /** Checks whether provenance contains the stated source attempt. */
    private static boolean containsSource(ViewProvenance provenance, SourceAttempt source) {
        if (provenance instanceof ViewProvenance.SingleSourcePath path)
            return path.source() == source;
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) provenance;
        for (ViewProvenance.Contribution contribution : composite.contributions())
            if (contribution.source().isPresent() && contribution.source().get() == source
                    || containsSource(contribution.inputProvenance(), source)) return true;
        return false;
    }

    /** Throws an evidence-location validation error naming the field. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /**
     * Associates an evidence location in a derived view with its leaf location and provenance.
     *
     * @param viewLocation location in the composed view
     * @param leafLocation location in the underlying leaf input
     * @param provenance provenance describing the view mapping
     * @param source source attempt associated with the leaf location
     */
    record ViewAndLeaf(
            EvidenceLocation viewLocation,
            EvidenceLocation leafLocation,
            ViewProvenance provenance,
            SourceAttempt source)
            implements EvidenceLocation {
        /** Requires view and leaf locations, provenance, and a matching source attempt. */
        public ViewAndLeaf {
            ModelSupport.require(viewLocation, "viewLocation");
            ModelSupport.require(leafLocation, "leafLocation");
            ModelSupport.require(provenance, "provenance");
            ModelSupport.require(source, "source");
            if (viewLocation instanceof ViewAndLeaf
                    || leafLocation instanceof ViewAndLeaf
                    || !(provenance.terminal() instanceof ViewTerminal.Completed)
                    || !containsSource(provenance, source)) invalid("provenance");
            validateRange(viewLocation, "viewLocation");
            validateRange(leafLocation, "leafLocation");
        }

        /** Checks that a location has the range metadata required for the enclosing evidence. */
        private static void validateRange(EvidenceLocation location, String field) {
            if (location instanceof ArtifactByteRange range) {
                java.math.BigInteger end =
                        new java.math.BigInteger(range.offset().toUnsignedString())
                                .add(new java.math.BigInteger(range.length().toUnsignedString()));
                if (end.compareTo(
                                java.math.BigInteger.ONE
                                        .shiftLeft(64)
                                        .subtract(java.math.BigInteger.ONE))
                        > 0) invalid(field);
            }
        }
    }

    /**
     * Locates an initialized object through its symbol and offsets within a mapped image.
     *
     * @param symbolName symbol name
     * @param typeName type name
     * @param symbolTextOffset symbol offset relative to the text section
     * @param textImageOffset text image offset
     * @param imageByteOffset image byte offset
     * @param effectiveImageByteCount effective image byte count
     * @param objectByteSize object byte size
     */
    record InitializedObject(
            String symbolName,
            String typeName,
            UInt64 symbolTextOffset,
            UInt64 textImageOffset,
            UInt64 imageByteOffset,
            UInt64 effectiveImageByteCount,
            UInt64 objectByteSize)
            implements EvidenceLocation {
        /** Requires nonblank symbol and type names and non-null offset and size values. */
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

    /**
     * Identifies a byte interval within an artifact.
     *
     * @param offset byte offset
     * @param length byte count
     */
    record ArtifactByteRange(UInt64 offset, UInt64 length) implements EvidenceLocation {
        /** Requires non-null artifact offset and length values. */
        public ArtifactByteRange {
            ModelSupport.require(offset, "offset");
            ModelSupport.require(length, "length");
        }
    }

    /**
     * Locates an instruction range within a named function and address space.
     *
     * @param symbolName symbol name
     * @param functionStart function start offset in the selected address space
     * @param addressSpace instruction address space
     * @param instructionOffset instruction byte offset
     * @param byteLength byte length
     */
    record FunctionOffset(
            String symbolName,
            UInt64 functionStart,
            AddressSpace addressSpace,
            UInt64 instructionOffset,
            int byteLength)
            implements EvidenceLocation {
        /** Requires a valid symbol, address space, and nonempty instruction range. */
        public FunctionOffset {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.require(functionStart, "functionStart");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(instructionOffset, "instructionOffset");
            if (byteLength < 1) invalid("byteLength");
        }
    }

    /**
     * Identifies a record by its ordinal in a live record stream.
     *
     * @param recordIndex record index
     */
    record LiveRecord(UInt64 recordIndex) implements EvidenceLocation {
        /** Requires a nonnegative record index. */
        public LiveRecord {
            ModelSupport.require(recordIndex, "recordIndex");
        }
    }

    /**
     * Identifies evidence by a stable derived-value key.
     *
     * @param key fact or predicate key
     */
    record Derived(String key) implements EvidenceLocation {
        /** Requires a valid nonblank derivation key. */
        public Derived {
            ModelSupport.requireFactKey(key, "key");
        }
    }
}
