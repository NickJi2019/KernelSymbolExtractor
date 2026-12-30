# Inspect metadata before querying it

**English** · [简体中文](inspect-metadata_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

To extract values immediately, use the [runnable examples](../tutorials/extraction.md).

This example retains [`KernelResources.prepare`](prepared-resources.md), deprecated in 1.1.0. These examples read bytes from a selected view. Keep the owner open through the last read.

Choose the section for your input. The examples take a `ByteBuffer`
and inspect a bounded view. They show the ready path. Handle other
[preparation outcomes](prepared-resources.md#who-closes-what) in your caller.

## Check a standalone BTF header

Use `btfSource` for a raw AArch64 little-endian table. For a sysfs snapshot
use `KernelSource.sysfsBtf` with the same target. Select a `BtfTable` for
prepared analysis. A conversion result from `KernelBtfConversions` is a
different type and cannot be passed to `KernelExtractors.btf()`.

```java
PreparationOutcome outcome = KernelResources.prepare(
    KernelSource.rawBtf(btfSource, BtfTarget.AARCH64_LE));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        BtfTable table = prepared.resources().stream()
                .filter(BtfTable.class::isInstance).map(BtfTable.class::cast)
                .findFirst().orElse(null);
        if (table == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        ByteBuffer header = table.readFully(0, 24);
        var bytes = header.asReadOnlyBuffer();
        System.out.printf("BTF magic bytes = %02x %02x, version = %d%n",
                bytes.get(0) & 0xff, bytes.get(1) & 0xff, bytes.get(2) & 0xff);
    }
}
```

For little-endian BTF version 1, expect `BTF magic bytes = 9f eb, version = 1`.
This preview reads only the fixed header.

## Preview a symbol file

Use `systemMapSource` for the [tutorial file](../tutorials/first-symbol.md).
For other formats, [choose the correct source](../reference/inputs.md#symbol-text).
The prefix can end in the middle of a record. Preparation checks the first
complete record only. Run a symbol query to inspect the rest.

```java
PreparationOutcome symbols = KernelResources.prepare(
    KernelSource.systemMap(systemMapSource));
if (symbols instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        SymbolText text = prepared.resources().stream()
                .filter(SymbolText.class::isInstance).map(SymbolText.class::cast)
                .findFirst().orElse(null);
        if (text == null) {
            // Inspect prepared.attempts(); Ready may contain no matching resource.
            return;
        }
        int length = (int) Math.min(64L, text.size());
        if (length > 0) {
            ByteBuffer prefix = text.readFully(0, length);
            System.out.print(java.nio.charset.StandardCharsets.US_ASCII
                    .decode(prefix.asReadOnlyBuffer()));
        }
    }
}
```

The tutorial file fits in 64 bytes, so both lines should appear.
The example assumes ASCII text.

## Find symbol sections in vmlinux

Supply the ELF as `vmlinux`. Each symbol table exposes its section index and
address space. Keep the owner open if you use BTF or data sections alongside it.

```java
PreparationOutcome outcome = KernelResources.prepare(KernelSource.elfVmlinux(vmlinux));
if (outcome instanceof PreparationOutcome.Ready ready) {
    try (PreparedResources prepared = ready.resources()) {
        for (KernelResource resource : prepared.resources()) {
            if (resource instanceof ElfSymbolTable symbols) {
                System.out.println(symbols.sectionName());
                int sectionIndex = symbols.sectionIndex();
                AddressSpace space = symbols.addressSpace(); // STATIC_VIRTUAL
            }
        }
    }
}
```
