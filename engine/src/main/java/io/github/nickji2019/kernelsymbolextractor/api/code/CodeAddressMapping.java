/*
 * Describes how analyzed code maps to a kernel resource and its byte range.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;

/** Format-derived code coordinates. No image digest or assertion of cross-input kernel identity. */
public sealed interface CodeAddressMapping permits CodeAddressMapping.LinuxImage {
    /**
     * Returns the origin of the resource containing the analyzed code.
     *
     * @return origin of the mapped resource
     */
    ResourceOrigin resourceOrigin();

    /**
     * Returns the byte count of the mapped resource.
     *
     * @return number of bytes in the mapped resource
     */
    UInt64 resourceByteCount();

    /**
     * ARM64 Linux Image places _text at byte zero; load-placement text_offset is unrelated.
     *
     * @param resourceOrigin origin of the mapped resource
     * @param resourceByteCount number of bytes in the mapped resource
     */
    record LinuxImage(ResourceOrigin resourceOrigin, UInt64 resourceByteCount)
            implements CodeAddressMapping {
        /**
         * Defines a Linux image mapping with the resource origin and byte extent used for code
         * analysis.
         */
        public LinuxImage {
            ModelSupport.require(resourceOrigin, "resourceOrigin");
            ModelSupport.require(resourceByteCount, "resourceByteCount");
        }
    }

    /**
     * Checks whether the word record falls within the image mapping described by this value.
     *
     * @param word instruction record to map
     * @return whether the word maps to this resource
     */
    default boolean maps(CodeWordRecord word) {
        long size = resourceByteCount().toBits();
        return word.textRelativePc().equals(word.imageOffset())
                && Long.compareUnsigned(size, 4) >= 0
                && Long.compareUnsigned(word.imageOffset().toBits(), size - 4) <= 0;
    }
}
