package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;

/** Format-derived code coordinates. No image digest or assertion of cross-input kernel identity. */
public sealed interface CodeAddressMapping permits CodeAddressMapping.LinuxImage {
    ResourceOrigin resourceOrigin();
    UInt64 resourceByteCount();
    /** ARM64 Linux Image places _text at byte zero; load-placement text_offset is unrelated. */
    record LinuxImage(ResourceOrigin resourceOrigin, UInt64 resourceByteCount) implements CodeAddressMapping {
        public LinuxImage {
            ModelSupport.require(resourceOrigin,"resourceOrigin"); ModelSupport.require(resourceByteCount,"resourceByteCount");
        }
    }
    default boolean maps(CodeWordRecord word) {
        long size=resourceByteCount().toBits();
        return word.textRelativePc().equals(word.imageOffset()) && Long.compareUnsigned(size,4)>=0
                && Long.compareUnsigned(word.imageOffset().toBits(),size-4)<=0;
    }
}
