package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;

/** Immutable format/section mapping used for the recorded Code instruction coordinates. */
public sealed interface CodeAddressMapping permits CodeAddressMapping.LinuxImage, CodeAddressMapping.ElfSection {
    ResourceOrigin resourceOrigin();
    UInt64 resourceByteCount();

    /** Standard ARM64 Linux Image format places _text at Image byte zero. */
    record LinuxImage(ResourceOrigin resourceOrigin, UInt64 resourceByteCount) implements CodeAddressMapping {
        public LinuxImage { ModelSupport.require(resourceOrigin, "resourceOrigin"); ModelSupport.require(resourceByteCount, "resourceByteCount"); }
    }
    /** Linked ELF section mapping, retaining the supplied static _text and section addresses. */
    record ElfSection(ResourceOrigin resourceOrigin, UInt64 resourceByteCount,
            UInt64 staticTextAddress, UInt64 sectionVirtualAddress) implements CodeAddressMapping {
        public ElfSection {
            ModelSupport.require(resourceOrigin, "resourceOrigin"); ModelSupport.require(resourceByteCount, "resourceByteCount");
            ModelSupport.require(staticTextAddress, "staticTextAddress"); ModelSupport.require(sectionVirtualAddress, "sectionVirtualAddress");
        }
    }
    default boolean maps(CodeWordRecord record) {
        long offset = record.textRelativePc().toBits();
        if (this instanceof ElfSection elf) {
            long address = elf.staticTextAddress().toBits() + offset;
            if (Long.compareUnsigned(address, elf.staticTextAddress().toBits()) < 0
                    || Long.compareUnsigned(address, elf.sectionVirtualAddress().toBits()) < 0) return false;
            offset = address - elf.sectionVirtualAddress().toBits();
        }
        long size = resourceByteCount().toBits();
        return offset == record.imageOffset().toBits() && Long.compareUnsigned(size, 4) >= 0
                && Long.compareUnsigned(offset, size - 4) <= 0;
    }
}
