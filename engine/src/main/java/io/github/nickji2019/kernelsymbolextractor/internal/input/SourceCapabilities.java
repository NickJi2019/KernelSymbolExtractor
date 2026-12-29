package io.github.nickji2019.kernelsymbolextractor.internal.input;

import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import java.util.Set;

/** Possible resource families from a declaration. Presence is unknown until acquisition. */
public enum SourceCapabilities {
    IMAGE, BTF, SYMBOLS, ELF_DATA, TREE, IOMEM;

    public static Set<SourceCapabilities> of(SourceKind source) {
        return switch (source) {
            case ANDROID_BOOT, ARM64_IMAGE -> Set.of(IMAGE, BTF, SYMBOLS);
            case ELF_VMLINUX -> Set.of(BTF, SYMBOLS, ELF_DATA);
            case RAW_BTF, SYSFS_BTF_VMLINUX -> Set.of(BTF);
            case SYSTEM_MAP, KALLSYMS_TEXT, PROC_KALLSYMS -> Set.of(SYMBOLS);
            case RAW_FDT, VENDOR_BOOT, DTBO, ELF_DEVICE_TREES -> Set.of(TREE);
            case IOMEM -> Set.of(IOMEM);
        };
    }
}
