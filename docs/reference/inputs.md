# Choose a source

Pass an [ArtifactSource](../tutorials/first-symbol.md#why-the-adapter) to a
`KernelSource` factory. Select the factory from the source's contents.
The same filename can refer to different formats.

## Symbol text

| Input | Factory | Query address space |
|---|---|---|
| System.map from a build | `systemMap(source)` | `STATIC_VIRTUAL` |
| Saved /proc/kallsyms | `procKallsyms(source)` | `RUNTIME_VIRTUAL` |
| Other saved kallsyms text | `kallsymsText(source, space)` | Use the space of the original producer |

A build address and a runtime address can differ. If a snapshot hides
addresses, a symbol name alone cannot restore the missing value.

## Kernel images

| Input | Factory | What to look for |
|---|---|---|
| Android boot v3/v4 with a kernel payload | `androidBoot(source)` | Embedded BTF and kernel symbols |
| ARM64 Image, raw, gzip or legacy LZ4 | `arm64Image(source)` | Embedded BTF and kernel symbols |
| ELF vmlinux | `elfVmlinux(source)` | BTF section and ELF symbol table |
| Standalone BTF bytes | `rawBtf(source, target)` | Types, layouts, members and enumerators |
| Saved /sys/kernel/btf/vmlinux | `sysfsBtf(source, target)` | The same type queries as raw BTF |

A recognized image can lack either table. A standalone BTF snapshot is
different from the ELF file sometimes also named vmlinux. Supply the BTF
target for the kernel that produced the bytes.

For initialized data, [supply the Image mapping](../guides/prepared-resources.md#supply-initialized-object-mappings).
A virtual address cannot be used directly as a byte index.

## Device trees

Use `rawFdt` for a single blob, `vendorBoot` for a vendor boot container,
`dtbo` for an overlay table and `elfWithDeviceTrees` for embedded trees.
[Select the base and overlays](../guides/prepared-resources.md#prepare-and-scan-device-trees)
in the order intended for the device. A container can hold several choices.

A [named physical region](physical-layout.md) describes a firmware declaration.
It cannot by itself establish the address used by a running kernel.
