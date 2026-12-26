/*
 * Selects a device-tree child either by child index or by an ELF byte span.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;

/**
 * Caller-selected child within a declared input. ELF children use their exact file span.
 *
 * @param input kernel input containing the selected child
 * @param childIndex child index
 * @param elfOffset ELF span offset
 * @param elfTotalSize ELF span size
 */
public record DeviceTreeChild(
        KernelInput input, Integer childIndex, UInt64 elfOffset, UInt64 elfTotalSize) {
    /**
     * Creates a child selection by index from the supplied kernel input.
     *
     * @param input kernel input containing the selected child
     * @param childIndex child index
     */
    public DeviceTreeChild(KernelInput input, int childIndex) {
        this(input, Integer.valueOf(childIndex), null, null);
    }

    /** Requires an input and a nonnegative child index. */
    public DeviceTreeChild {
        ModelSupport.require(input, "input");
        if ((elfOffset == null) != (elfTotalSize == null)
                || (elfOffset == null
                        && (childIndex == null
                                || childIndex < 0
                                || input instanceof KernelInput.ElfWithDeviceTrees))
                || (elfOffset != null
                        && (!(input instanceof KernelInput.ElfWithDeviceTrees)
                                || childIndex != null
                                || Long.compareUnsigned(elfTotalSize.toBits(), 40) < 0)))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "childIndex");
    }

    /**
     * Creates a child selection by zero-based child index.
     *
     * @param input kernel input containing the selected child
     * @param childIndex child index
     * @return device-tree child selected by index
     */
    public static DeviceTreeChild index(KernelInput input, int childIndex) {
        return new DeviceTreeChild(input, childIndex);
    }

    /**
     * Creates a child selection by ELF file offset and bounded total size.
     *
     * @param input kernel input containing the selected child
     * @param fileOffset file offset
     * @param totalSize total span size
     * @return device-tree child selecting an ELF file span
     */
    public static DeviceTreeChild elfOffset(
            KernelInput input, UInt64 fileOffset, UInt64 totalSize) {
        ModelSupport.require(fileOffset, "fileOffset");
        ModelSupport.require(totalSize, "totalSize");
        return new DeviceTreeChild(input, null, fileOffset, totalSize);
    }

    /**
     * Reports whether this selection uses an ELF byte span rather than an index.
     *
     * @return whether the child selects an ELF span
     */
    public boolean usesElfSpan() {
        return elfOffset != null;
    }
}
