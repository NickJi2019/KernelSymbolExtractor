package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;

/**
 * Caller-selected child within a declared input. ELF children use their exact file span.
 */
public record DeviceTreeChild(KernelInput input, Integer childIndex, UInt64 elfOffset, UInt64 elfTotalSize) {
    public DeviceTreeChild(KernelInput input, int childIndex) {
        this(input, Integer.valueOf(childIndex), null, null);
    }

    public DeviceTreeChild {
        ModelSupport.require(input, "input");
        if ((elfOffset == null) != (elfTotalSize == null) ||
                (elfOffset == null && (childIndex == null || childIndex < 0 || input instanceof KernelInput.ElfWithDeviceTrees)) ||
                (elfOffset != null && (!(input instanceof KernelInput.ElfWithDeviceTrees) || childIndex != null ||
                        Long.compareUnsigned(elfTotalSize.toBits(), 40) < 0))) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "childIndex");
    }

    public static DeviceTreeChild index(KernelInput input, int childIndex) {
        return new DeviceTreeChild(input, childIndex);
    }

    public static DeviceTreeChild elfOffset(KernelInput input, UInt64 fileOffset, UInt64 totalSize) {
        ModelSupport.require(fileOffset, "fileOffset");
        ModelSupport.require(totalSize, "totalSize");
        return new DeviceTreeChild(input, null, fileOffset, totalSize);
    }

    public boolean usesElfSpan() {
        return elfOffset != null;
    }
}
