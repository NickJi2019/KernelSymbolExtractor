/*
 * Maps coordinates between an original artifact and a converted view.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.math.BigInteger;

/** Proven relation between an output-view coordinate and its input source. */
public sealed interface CoordinateMapping
        permits CoordinateMapping.Exact, CoordinateMapping.ContainerRangeOnly {
    /** Converts an unsigned 64-bit coordinate to a nonnegative integer for range arithmetic. */
    private static BigInteger unsigned(UInt64 value) {
        return new BigInteger(value.toUnsignedString());
    }

    /**
     * Describes a one-to-one mapping between an input range and an output range of equal length.
     *
     * @param inputOffset starting byte offset in the input artifact
     * @param outputOffset starting byte offset in the output artifact
     * @param length byte length of the mapped input and output ranges
     */
    record Exact(UInt64 inputOffset, UInt64 outputOffset, UInt64 length)
            implements CoordinateMapping {
        /** Validates and stores a nonnegative exact mapping range. */
        public Exact {
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(outputOffset, "outputOffset");
            ModelSupport.require(length, "length");
            if (unsigned(length).signum() == 0
                    || unsigned(inputOffset).add(unsigned(length)).bitLength() > 64
                    || unsigned(outputOffset).add(unsigned(length)).bitLength() > 64)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "length");
        }
    }

    /**
     * Describes an input range whose container is known but whose output coordinates are not
     * mapped.
     *
     * @param inputOffset starting byte offset in the input artifact
     * @param inputLength byte length of the input region
     */
    record ContainerRangeOnly(UInt64 inputOffset, UInt64 inputLength) implements CoordinateMapping {
        /** Validates and stores a nonnegative input container range. */
        public ContainerRangeOnly {
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(inputLength, "inputLength");
            if (unsigned(inputLength).signum() == 0
                    || unsigned(inputOffset).add(unsigned(inputLength)).bitLength() > 64)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "inputLength");
        }
    }
}
