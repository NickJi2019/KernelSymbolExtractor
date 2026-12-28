# Choose a source

**English** · [简体中文](inputs_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Pass a JDK `Path` or `ByteBuffer` to a `KernelSource` factory. For an array,
use `ByteBuffer.wrap(bytes)`. Select the factory from the contents; a filename
alone does not establish the format.

`ByteBuffer` input borrows its remaining window without copying or changing the
caller cursor. Keep all writable aliases stable until the blocking call returns,
the asynchronous task reaches its terminal state after cleanup, or
`PreparedResources.close()` completes when preparing explicitly. A read-only view
still shares its original storage. The caller owns any buffer or mapping.
Closing an owner releases its acquired resources; it does not clear every reference
to the input. A retained `KernelSource` or report provenance can still retain the
borrowed buffer's backing storage.

`Path` input opens lazily. The library owns and closes its read channel, captures
the size, and performs positional reads. It does not snapshot the file; keep the
contents stable during use. The CLI makes its own private file snapshot and deletes
it after the prepared owner closes.

Public `KernelResource.readFully` results are independent read-only `ByteBuffer`
snapshots of 1 through `KernelResource.MAX_READ_BYTES` bytes. BTF material and tree
chunk accessors return fresh cursors over independent result storage; these bytes
remain usable after closing the prepared owner. Public constructors copy their
input window. No caller-facing Okio dependency or custom byte-block type is required.

## Symbol text

| Input                     | Factory                       | Query address space                    |
|---------------------------|-------------------------------|----------------------------------------|
| System.map from a build   | `systemMap(source)`           | `STATIC_VIRTUAL`                       |
| Saved /proc/kallsyms      | `procKallsyms(source)`        | `RUNTIME_VIRTUAL`                      |
| Other saved kallsyms text | `kallsymsText(source, space)` | Use the space of the original producer |

A build address and a runtime address can differ. If a snapshot hides
addresses, a symbol name alone cannot restore the missing value.

Use `STATIC_VIRTUAL` for the native addresses in a build map, ELF vmlinux
or an Image (including one inside a boot container). `TEXT_RELATIVE` asks for
the distance from `_text` in the same source. It requires a usable, unambiguous
nonzero base at or below the symbol. In the [example](../tutorials/extraction.md#symbols),
`0x1020 - 0x1000 = 0x20`. That difference alone does not locate a byte in a file.

## Kernel images

| Input                                    | Factory                    | What to look for                        |
|------------------------------------------|----------------------------|-----------------------------------------|
| Android boot v3/v4 with a kernel payload | `androidBoot(source)`      | Embedded BTF, kernel symbols and rule-based ARM64 instruction analysis         |
| ARM64 Image, raw, gzip or legacy LZ4     | `arm64Image(source)`       | Embedded BTF, kernel symbols and rule-based ARM64 instruction analysis         |
| ELF vmlinux                              | `elfVmlinux(source)`       | BTF section and ELF symbol table        |
| Standalone BTF bytes                     | `rawBtf(source, target)`   | Types, layouts, members and enumerators |
| Saved /sys/kernel/btf/vmlinux            | `sysfsBtf(source, target)` | The same type queries as raw BTF        |

A recognized image can lack either table. A standalone BTF snapshot is
different from the ELF file sometimes also named vmlinux. Supply the BTF
target for the kernel that produced the bytes.

For initialized data, [supply the Image mapping](../guides/initialized-data.md).
A virtual address cannot be used directly as a byte index.

## Format boundaries

- **Boot and Image.** The Android boot reader expects header version 3 or 4
  and a kernel payload. A ramdisk-only image cannot supply an Image.
  The ARM64 decoder accepts raw bytes, one gzip member or one legacy LZ4
  frame. Modern LZ4 frames and concatenated compressed streams are unsupported.
- **ELF vmlinux.** Section preparation expects ELF64 AArch64, version 1,
  little- or big-endian, with type `ET_EXEC` or `ET_DYN`. A relocatable
  module (`ET_REL`) is outside this path. Look for an ordinary symbol table
  with its linked strings and a separate BTF section. A stripped file can
  lack either.
- **Standalone BTF.** Declare `BtfTarget.AARCH64_LE` or
  `BtfTarget.AARCH64_BE` for the producing kernel. The target is independent
  of the machine running the Java application.

## Device trees

Use `rawFdt` for a single blob, `vendorBoot` for a vendor boot container,
`dtbo` for an overlay table and `elfWithDeviceTrees` for embedded trees.
[Select the base and overlays](../guides/device-trees.md)
in the order intended for the device. A container can hold several choices.

A [named physical region](physical-layout.md) describes a firmware declaration.
It cannot by itself establish the address used by a running kernel.

## Which inputs can answer my question?

| Question                         | Required material                                                   | Important limit                                                                        |
|----------------------------------|---------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| Symbol address                   | System.map, kallsyms, ELF symbols or an Image with embedded symbols | Use the producer's address space. Hidden addresses cannot be reconstructed from names. |
| Type size, member offset or enum | Standalone BTF or BTF inside ELF or an Image                        | Missing type information can leave a query unanswered.                                 |
| Member offset or boolean from instructions | A prepared ARM64 Image and the symbols required by the rule | [Code](../guides/code-provider.md) requires a configured matching rule. ELF code views are unsupported. |
| Initialized object               | Image bytes, a mapping, a relative symbol and a layout              | All dependencies must agree. See [the example](../guides/initialized-data.md).         |
| Node or property                 | Selected FDT and any ordered overlays                               | The library cannot choose the active board configuration for you.                      |
| Named firmware region            | A selected tree with the supported MemoryMap property               | A declaration does not establish a runtime address.                                    |
| Inspect saved /proc/iomem text   | `KernelSource.iomem(source)` prepared as `IomemText`                | Range labels alone do not identify the kernel load address.                            |

An Android boot container must contain a usable payload for Image queries.
Select `elfVmlinux` for sections and `elfWithDeviceTrees` for embedded trees.
These factories answer different questions about the same container.
