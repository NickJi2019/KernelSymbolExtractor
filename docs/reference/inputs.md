# Choose a source

**English** · [简体中文](inputs_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Pass a JDK `Path` or `ByteBuffer` to a `KernelSource` format factory. Use
`ByteBuffer.wrap(bytes)` for an existing array. Select the format from the contents.

The Java entry points `extract` and `extractAsync` select sources from the queries and their dependencies. For example, a missing System.map file does not fail a BTF-only type query. A rule can still require symbols, and an object report can require a layout, even when you do not request those facts directly. To inspect all views of a specific source, you can still use [explicit preparation](../guides/prepared-resources.md). The method is deprecated since 1.1.0. Close the returned owner after use.

## Choose file or memory input

| Input | Storage and reads | Caller responsibility |
|---|---|---|
| `Path` | The factory does no I/O. KSE opens and closes its own read channels during use; it does not copy the whole file at the entry point. | Keep the file available and its contents unchanged during use. Opening it does not freeze its contents. |
| `ByteBuffer` | The factory captures the remaining window without copying bytes or changing the caller's cursor. Readers have independent cursors over shared storage. | Keep the backing storage valid and unchanged, including through other writable aliases. |
| CLI input file | CLI creates a private disk snapshot for each selected input ID, then deletes it after analysis resources close. | Keep the source stable while capture is running. |

Preparing a compressed image can create a decompressed temporary file. Input borrowing does not
mean that every parser or returned result is free of copies.

## When can I change or release inputs?

Keep the input valid and unchanged until the relevant endpoint below:

| Calling style | End of input use | Who closes resources? |
|---|---|---|
| Synchronous `extract` | The call returns or throws, after cleanup. | KSE closes its channels and temporary files. |
| `extractAsync` | The task reaches a terminal state after cleanup. | The task closes its resources. `cancel()` only requests a stop; `task.close()` waits for cleanup. |
| Explicit `KernelResources.prepare` | All borrowers have finished and `PreparedResources.close()` completes. | The caller closes the prepared owner, normally with try-with-resources. |

KSE does not release caller-owned buffers or memory mappings. A completed report's detached values
and byte snapshots remain usable after prepared resources close; live resource views do not.
If the same input is used by several calls or tasks, wait for all of them before modifying or releasing it.

Closing a resource and reclaiming memory are different. Closing a prepared owner releases its acquired
resources, but a retained `KernelSource` or report provenance can still retain a borrowed buffer's
backing storage. Ordinary heap storage becomes eligible for garbage collection only after those
references are gone; closing an owner does not force collection or unmap caller-owned memory.

## When do I need an independent snapshot?

| Term | Meaning |
|---|---|
| Stable input | The caller keeps the contents unchanged while they are in use. |
| Read-only view | Writes through this view are forbidden; another alias may still modify the same storage. |
| Independent snapshot | Separate storage whose contents are unaffected by later changes to the original input. |

A locally created array that stays unchanged can be wrapped directly. If the original array must be
modified before extraction ends, copy it once before submitting the call:

```java
var source = KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes.clone()));
```

The original must be stable while the copy is made. `asReadOnlyBuffer()` alone does not make a snapshot.
For files that cannot remain stable during analysis, finish copying to a private file before passing its `Path`.

Public `KernelResource.readFully` returns an independent read-only `ByteBuffer` snapshot of
1 through `KernelResource.MAX_READ_BYTES` bytes. BTF material and tree chunk accessors return fresh
cursors over independent result storage, without copying the bytes on each access. Public byte-result
constructors copy their input window. See [result handling](../guides/reading-results.md).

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
