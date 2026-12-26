package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.math.BigInteger;

/**
 * Proven relation between an output-view coordinate and its input source.
 */
public sealed interface CoordinateMapping permits CoordinateMapping.Exact,
        CoordinateMapping.ContainerRangeOnly {
    private static BigInteger unsigned(UInt64 value) {
        return new BigInteger(value.toUnsignedString());
    }

    record Exact(UInt64 inputOffset, UInt64 outputOffset, UInt64 length) implements CoordinateMapping {
        public Exact {
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(outputOffset, "outputOffset");
            ModelSupport.require(length, "length");
            if (unsigned(length).signum() == 0
                    || unsigned(inputOffset).add(unsigned(length)).bitLength() > 64
                    || unsigned(outputOffset).add(unsigned(length)).bitLength() > 64)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "length");
        }
    }

    record ContainerRangeOnly(UInt64 inputOffset, UInt64 inputLength) implements CoordinateMapping {
        public ContainerRangeOnly {
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(inputLength, "inputLength");
            if (unsigned(inputLength).signum() == 0
                    || unsigned(inputOffset).add(unsigned(inputLength)).bitLength() > 64)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "inputLength");
        }
    }
}
