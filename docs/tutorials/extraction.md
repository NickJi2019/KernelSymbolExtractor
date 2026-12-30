# Run the extraction examples

**English** · [简体中文](extraction_ZH.md)

[Documentation home](../README.md) · [Install KSE](../guides/installation.md) · [API entry points](../reference/api.md)

Run this command from the repository root with JDK 21. It uses Maven
Central's `1.1.0` release and the [bundled synthetic files](../../samples/first-symbol/shared).
The files are small enough to read in memory. No device is required.

```sh
./gradlew -q -p samples/first-symbol/java run --args=all
```

This command runs all six providers, followed by streaming scans. Compare these lines with your output.

| Provider | Expected output |
|---|---|
| Symbol | `example_start = 0x1020` |
| BTF | `sizeof(sample) = 8` |
| Code | `sample_answer.returns_42 = true` |
| StaticData | `sample_default.counter = 90` |
| DeviceTree | `model = Example Board` |
| PhysicalLayout | `DemoPool = 0x2000 size 0x100` |

The boot and physical layout examples deliberately ask for information missing from their inputs, so some lines also report `NO_CANDIDATE`.

[Symbols](#symbols) · [BTF](#btf-types) · [Code](#code) · [Boot image](#boot-image) ·
[Initialized data](#initialized-data) · [Device tree](#device-tree) ·
[Physical layout](#physical-layout) · [Streaming scans](#streaming-scans)

## Try your own file

Run either command from the repository root. Replace the path and names
with ones from your build. Gradle resolves these relative paths from
`samples/first-symbol/java`. An absolute path works from any sample directory.

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/boot.img sample_default sample'
```

The map lookup prints `0x1020`. The second call prints a missing symbol
table and a usable type size. For [an unreadable file, wrong format or missing name](../guides/reading-results.md#why-did-i-get-no_candidate),
check the reason next to the result.

## Use the examples in your project

In a Java 17 project with the [engine dependency](../guides/installation.md#jvm),
copy these two sample classes to `src/main/java/example/`. They are application
code, separate from the published library.

- [FirstSymbol.java](../../samples/first-symbol/common/example/FirstSymbol.java) snapshots small byte arrays and formats missing answers.
- [Examples.java](../../samples/first-symbol/common/example/Examples.java) contains the queries and result handling used on both platforms.

Copy the [shared directory](../../samples/first-symbol/shared) beside your
`build.gradle.kts`. Save this launcher as `src/main/java/example/TryExamples.java`.
Run `example.TryExamples.main` with the project root as working directory.
Every path in this launcher starts at `shared/`. Keep the underlying files
unchanged while KSE reads them.

```java
package example;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.ByteBuffer;

public class TryExamples {
    public static void main(String[] args) throws IOException {
        var map = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/System.map")));
        var types = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/types.btf")));
        var boot = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/boot.img")));
        var objects = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/objects.map")));
        var board = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(Path.of("shared/board.dtb")));
        Examples.symbols(map, "example_start", UInt64.fromBits(0x1010));
        Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE");
        Examples.code();
        Examples.boot(boot, "sample_default", "sample");
        Examples.initialized(boot, objects, "sample_default", "sample", UInt64.fromBits(0));
        Examples.tree(board, "/memory@1000", "model");
        Examples.physical(board, "DemoPool");
        Examples.scanSymbols(map, "example_");
        Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample");
        Examples.scanTree(board);
    }
}
```

Keep just the calls you need. On [Android](android.md#reuse-the-other-queries),
supply an app-owned `ByteBuffer` in place of the desktop file-loading calls.

### How each result is read

The methods below are excerpts from `Examples.java`. The sample checks
`usable()` independently for every result. A missing answer prints its
attempts and leaves the other queries available.

```java
static <T extends FactValue> Optional<T> answer(String label, FactResult<T> result) {
    if (!result.usable()) {
        System.out.println(label + " = " + FirstSymbol.explain(result));
        return Optional.empty();
    }
    return Optional.of(result.candidates().get(0).value());
}

static String hex(UInt64 value) {
    return "0x" + Long.toUnsignedString(value.toBits(), 16);
}
```

This is the diagnostic formatter in `FirstSymbol.java`.

```java
public static String explain(FactResult<?> result) {
    var message = new StringBuilder()
            .append(result.state()).append(" (complete=").append(result.complete()).append(")");
    for (var attempt : result.attempts()) {
        message.append("\n  ").append(attempt.state());
        if (!"none".equals(attempt.reason().value())) {
            message.append(" ").append(attempt.reason());
        }
    }
    for (var diagnostic : result.diagnostics()) {
        message.append("\n  diagnostic = ").append(diagnostic);
    }
    if (!result.candidates().isEmpty() || !result.recoveredCandidates().isEmpty()) {
        message.append("\n  candidates = ").append(result.candidates().size())
                .append(", recovered = ").append(result.recoveredCandidates().size());
    }
    return message.toString();
}
```

In an application, retain the report to inspect [conflicting values,
recovered candidates and supporting facts](../guides/reading-results.md#diagnose-a-result).

## Symbols

`Examples.symbols(map, "example_start", UInt64.fromBits(0x1010))` reads the
[two-line map](../../samples/first-symbol/shared/System.map). The third parameter
is the starting address for a separate neighbor lookup. Supply your own
address or omit that query when adapting the method.

```java
public static void symbols(ByteBuffer input, String name, UInt64 after) {
    var source = KernelSource.systemMap(input);
    var address = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
    var relative = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
    var next = FactQuery.symbolNeighbor(after, AddressSpace.STATIC_VIRTUAL,
            SymbolNeighborDirection.AFTER);
    var report = KernelExtractors.extract(source, address, relative, next);
    answer(name, report.result(address)).ifPresent(value ->
            System.out.println(name + " = " + hex(value.value())));
    answer("relative to _text", report.result(relative)).ifPresent(value ->
            System.out.println("relative to _text = " + hex(value.value())));
    answer("neighbor", report.result(next)).ifPresent(value -> {
        for (var alias : value.aliases()) {
            System.out.println("after " + hex(after) + " = " + alias.name());
        }
    });
}
```
```text
example_start = 0x1020
relative to _text = 0x20
after 0x1010 = example_start
```

A neighbor can have several aliases. The relative value is the distance
from `_text` at `0x1000`. For saved kallsyms, [choose the producer's address space](../reference/inputs.md#symbol-text).

## BTF types

`Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE")`
reads a [little-endian BTF table](../../samples/first-symbol/shared/types.btf).
Supply the producing target, structure name, member, enum and constant.
Sizes and offsets here are in bytes.

```java
public static void types(ByteBuffer input, BtfTarget target, String type, String member,
                         String enumType, String constant) {
    var source = KernelSource.rawBtf(input, target);
    var size = FactQuery.typeSize(type);
    var offset = FactQuery.memberOffset(type, member);
    var layout = FactQuery.structLayout(type);
    var enumValue = FactQuery.enumValue(enumType, constant);
    var report = KernelExtractors.extract(source, size, offset, layout, enumValue);
    answer("sizeof(" + type + ")", report.result(size)).ifPresent(value ->
            System.out.println("sizeof(" + type + ") = " + value.value().toUnsignedString()));
    answer(member + " offset", report.result(offset)).ifPresent(value ->
            System.out.println(member + " offset = " + value.value().toUnsignedString()));
    answer("layout", report.result(layout)).ifPresent(value -> {
        for (var field : value.layout().members()) {
            System.out.println("member = " + field.name());
        }
    });
    answer(enumType + "." + constant, report.result(enumValue)).ifPresent(value ->
            System.out.println(enumType + "." + constant + " = " + value.value()));
}
```
```text
sizeof(sample) = 8
counter offset = 4
member = counter
Mode.ACTIVE = 7
```

For a saved sysfs table use `KernelSource.sysfsBtf(input, target)`.
For ELF vmlinux use `KernelSource.elfVmlinux(input)`.

Since 1.1.0, [query a System.map symbol and a BTF type size together](../guides/async-extraction.md#process-several-sources-together). The library schedules independent sources automatically.

## Code

`Examples.code()` asks a boolean question. Does every normal return from the synthetic function `sample_answer` produce 42?

The example builds a 512-byte ARM64 Image and a symbol map in memory. The function contains two instructions.
The rule describes the expected return value. The query uses the same key to retrieve the answer.
Call `extract` on the configured extractor because the default entry point has no rules.

```java
public static void code() {
    // A synthetic ARM64 Image with one function at byte 256.
    var image = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
    image.putLong(16, image.capacity());
    image.putInt(56, 0x644d5241); // ARM64 Image magic
    image.putInt(256, 0x52800540); // mov w0, #42
    image.putInt(260, 0xd65f03c0); // ret
    var symbols = "0000000000001000 T _text\n0000000000001100 T sample_answer\n";
    var sources = List.of(
            KernelSource.arm64Image(ByteBuffer.wrap(image.array())),
            KernelSource.systemMap(ByteBuffer.wrap(symbols.getBytes(StandardCharsets.US_ASCII))));

    var query = FactQuery.codePredicate("sample_answer.returns_42");
    var rule = CodeRules.codePredicate(query.key(), CodePatterns.returnsAll(
            CodePatterns.scope("sample_answer"), CodePatterns.argument(0), CodePatterns.u32(42)));
    var extractor = KernelExtractors.withCodeRules(new CodeRuleSet(List.of(rule)));
    var result = extractor.extract(sources, query).result(query);
    answer(query.key(), result).ifPresent(flag ->
            System.out.println(query.key() + " = " + flag.value()));
}
```

The output is `sample_answer.returns_42 = true`. Change the sample function's `0x52800540` to `0x52800560` so it returns 43. Leave the rule unchanged and the result becomes `false`. Both answers are usable booleans. If no usable candidate exists, `answer` prints the reason.

See [reading Code reports](../guides/code-provider.md#read) and [authoring rules](../guides/code-rules.md).

## Boot image

`Examples.boot(boot, "sample_default", "sample")` asks for a symbol and a
type in one blocking call. The [boot container](../../samples/first-symbol/shared/boot.img)
holds an ARM64 Image with the previous BTF table and no embedded symbol table.

```java
public static void boot(ByteBuffer input, String name, String type) {
    var source = KernelSource.androidBoot(input);
    var symbol = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
    var size = FactQuery.typeSize(type);
    var report = KernelExtractors.extract(source, symbol, size);
    var address = report.result(symbol);
    System.out.println(name + " = " + (address.usable()
            ? hex(address.candidates().get(0).value().value()) : FirstSymbol.explain(address)));
    var bytes = report.result(size);
    System.out.println("sizeof(" + type + ") = " + (bytes.usable()
            ? bytes.candidates().get(0).value().value().toUnsignedString() : FirstSymbol.explain(bytes)));
}
```
```text
sample_default = NO_CANDIDATE (complete=false)
  UNAVAILABLE symbol.no_table
sizeof(sample) = 8
```

The symbol search is incomplete. The size is still usable. Compare this
with [an invalid container](../guides/reading-results.md#why-did-i-get-no_candidate).
Use `KernelSource.arm64Image(input)` for a decoded Image or a
[supported compressed Image](../reference/inputs.md#format-boundaries).

## Initialized data

The following examples need an explicit image offset, a bound tree child or a streaming view. They retain [`KernelResources.prepare`](../guides/prepared-resources.md), deprecated in 1.1.0. Each try-with-resources block keeps its views open through the last read. For ordinary fact queries, follow the direct examples above.

`Examples.initialized(boot, objects, "sample_default", "sample", UInt64.fromBits(0))`
uses a [matching map](../../samples/first-symbol/shared/objects.map) to supply the
position missing from the previous lookup. BTF supplies the layout. The
last argument is the caller's known position of `_text` in the decoded Image.
Keep both owners open throughout the request.

```java
public static void initialized(ByteBuffer boot, ByteBuffer map, String name,
                               String type, UInt64 textImageOffset) throws IOException {
    try (var kernel = prepare(KernelSource.androidBoot(boot));
         var symbols = prepare(KernelSource.systemMap(map))) {
        var image = only(kernel, Arm64Image.class);
        var text = only(symbols, SymbolText.class);
        var layout = FactQuery.structLayout(type);
        var position = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
        var object = FactQuery.initializedObject(name, type);
        var request = AnalysisRequest.of(layout, position, object);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(image, text), Map.of(image, textImageOffset), List.of());
        var report = completed(outcome);
        var decoded = answer(name, report.result(object));
        if (!decoded.isPresent()) {
            answer("layout", report.result(layout));
            answer("position", report.result(position));
            return;
        }
        for (var member : decoded.get().value().members()) {
            var field = name + "." + member.layout().name();
            if (member.read() instanceof MemberResult.Value read
                    && read.value() instanceof InitializedValue.IntegerValue integer) {
                System.out.println(field + " = " + integer.bits().toUnsignedString());
            } else {
                System.out.println(field + " = " + member.read());
            }
        }
    }
}
```
```text
sample_default.counter = 90
```

The member starts at Image byte `0 + (0x1040 - 0x1000) + 4 = 68`.
Its little-endian bytes are `5a 00 00 00`. The sample prints integer bits
as unsigned. Only this fixture guarantees `_text` starts at zero. See
[Image mapping](../guides/initialized-data.md) and [preparation helpers](#preparation-helpers).

## Device tree

`Examples.tree(board, "/memory@1000", "model")` selects a node and a
separate property on the root. The [board source](../../samples/first-symbol/shared/board.dts)
defines a single tree. Bind child zero to its prepared blob using the
same source object for selection and preparation.

```java
public static void tree(ByteBuffer source, String path, String property) throws IOException {
    var selected = KernelSource.rawFdt(source);
    var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
    var view = DeviceTreeView.base(child);
    try (var owner = prepare(selected)) {
        var blob = only(owner, FdtBlob.class);
        var node = FactQuery.deviceTreeNode(view, path);
        var rootProperty = FactQuery.deviceTreeProperty(view, "/", property);
        var compatible = FactQuery.deviceTreeCompatible(view, "/");
        var memory = FactQuery.deviceTreeMemory(view);
        var reserved = FactQuery.deviceTreeReservedMemory(view);
        var request = AnalysisRequest.of(node, rootProperty, compatible, memory, reserved);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(), Map.of(), Map.of(child, blob), List.of());
        var report = completed(outcome);
        answer("node", report.result(node)).ifPresent(value ->
                System.out.println("node = " + value.path()));
        answer(property, report.result(rootProperty)).ifPresent(value -> {
            byte[] bytes = value.bytes();
            if (property.equals("model") && bytes.length > 0 && bytes[bytes.length - 1] == 0) {
                var model = new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
                System.out.println("model = " + model);
            } else {
                System.out.println(property + " length = " + bytes.length);
            }
        });
        answer("compatible", report.result(compatible)).ifPresent(value ->
                System.out.println("compatible = " + value.values()));
        answer("memory", report.result(memory)).ifPresent(value -> {
            for (var range : value.ranges()) {
                System.out.println("memory = " + hex(range.base()) + " size " + hex(range.size()));
            }
        });
        answer("reserved", report.result(reserved)).ifPresent(value -> {
            for (var range : value.ranges()) {
                System.out.println("reserved = " + hex(range.base()) + " size " + hex(range.size()));
            }
        });
    }
}
```
```text
node = /memory@1000
model = Example Board
compatible = [example,board]
memory = 0x1000 size 0x4000
reserved = 0x1000 size 0x200
```

`model` is a NUL-terminated string. The sample reports the byte length for
other root properties because they can contain arbitrary bytes.
For containers with multiple trees, [select a base and overlays](../guides/device-trees.md).

## Physical layout

`Examples.physical(board, "DemoPool")` selects a firmware `[MemoryMap]` row
by label in the `payload` property at `/sw/uefi/uefiplat`. Its base is
different from the reserved-memory node above.

```java
public static void physical(ByteBuffer source, String label) throws IOException {
    var selected = KernelSource.rawFdt(source);
    var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
    var view = DeviceTreeView.base(child);
    try (var owner = prepare(selected)) {
        var blob = only(owner, FdtBlob.class);
        var region = FactQuery.physicalRegion(view, label);
        var load = FactQuery.kernelPhysicalLoad(view);
        var offset = FactQuery.kernelPhysicalOffset(view);
        var request = AnalysisRequest.of(region, load, offset);
        var outcome = KernelExtractors.analyzer().analyzePrepared(
                request, List.of(), Map.of(), Map.of(child, blob), List.of());
        var report = completed(outcome);
        answer(label, report.result(region)).ifPresent(value -> {
            var range = value.range();
            System.out.println(label + " = " + hex(range.base()) + " size " + hex(range.size()));
        });
        answer("kernel load", report.result(load)).ifPresent(value ->
                System.out.println("kernel load = " + hex(value.value())));
        answer("physical offset", report.result(offset)).ifPresent(value ->
                System.out.println("physical offset = " + hex(value.value())));
    }
}
```
```text
DemoPool = 0x2000 size 0x100
kernel load = NO_CANDIDATE (complete=true)
  MISS physical_layout.value_not_observed
physical offset = NO_CANDIDATE (complete=true)
  MISS physical_layout.value_not_observed
```

The row establishes a declared region. The other two questions require
separate evidence. See [physical layout and its limits](../reference/physical-layout.md).

## Streaming scans

`Examples.scanSymbols(map, "example_")` counts matching records.
`Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample")` counts scalar
candidate events. `Examples.scanTree(board)` counts nodes. Each callback
runs during the call. Treat all counts as provisional. `Completed` means
a summary is available. Its providers can still report a failure.

The sample checks provider terminals, source counts and partial fact
events before printing a final count. A count describes events. Use a
typed result's `usable()` to decide whether to take a value. A valid
`1000 T sample` row followed by a malformed `BAD` row can emit a match
before `symbol.text_malformed`. The example marks that count incomplete.

```java
public static void scanSymbols(ByteBuffer input, String fragment) throws IOException {
    try (var owner = prepare(KernelSource.systemMap(input))) {
        var text = only(owner, SymbolText.class);
        var selection = new SymbolSelection.AllFragments(List.of(fragment), SymbolFilter.any());
        var count = new ScanCount();
        var outcome = KernelExtractors.scanSymbols(text, selection, record -> {
            count.check(record);
            if (record instanceof KernelRecord.SymbolMatch) count.observed++;
        });
        count.print("matching symbol records", outcome);
    }
}
```

```java
public static void scanTypes(ByteBuffer input, BtfTarget target, String type) throws IOException {
    try (var owner = prepare(KernelSource.rawBtf(input, target))) {
        var table = only(owner, BtfTable.class);
        var request = AnalysisRequest.of(FactQuery.typeSize(type));
        var call = new ProviderCall<>(KernelExtractors.btf(), table);
        var count = new ScanCount();
        var outcome = KernelExtractors.scan(request, call, record -> {
            count.check(record);
            if (record instanceof KernelRecord.ScalarCandidate) count.observed++;
        });
        count.print("BTF scalar observations", outcome);
    }
}
```

```java
public static void scanTree(ByteBuffer input) throws IOException {
    try (var owner = prepare(KernelSource.rawFdt(input))) {
        var blob = only(owner, FdtBlob.class);
        var count = new ScanCount();
        var outcome = KernelExtractors.scanDeviceTree(blob, record -> {
            if (record instanceof DeviceTreeRecord.Node) count.observed++;
        });
        count.print("nodes", outcome);
    }
}
```

```java
// The callbacks are synchronous. Keep only a counter and the first failure reason.
static final class ScanCount {
    long observed;
    String problem;

    void check(KernelRecord record) {
        if (problem != null) return;
        if (record instanceof KernelRecord.SourceEnd end && end.state() != SourceState.READY) {
            problem = end.state() + " " + end.reason();
        } else if (record instanceof KernelRecord.FactEnd.Partial partial) {
            problem = "PARTIAL " + partial.reason();
        }
    }

    void print(String label, ExtractionOutcome<AnalysisSummary> outcome) {
        if (!(outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> done)) {
            System.out.println(label + " unavailable: " + outcome);
            return;
        }
        var summary = done.report();
        var sources = summary.sourceCounts();
        boolean ready = problem == null && !summary.providers().isEmpty()
                && sources.getOrDefault(SourceState.READY, 0L) > 0;
        for (var provider : summary.providers()) {
            if (provider.terminal() != ProviderTerminalState.COMPLETED) {
                ready = false;
                System.out.println(provider.kind() + " " + provider.terminal() + " " + provider.reason());
            }
        }
        for (var entry : sources.entrySet()) {
            if (entry.getKey() != SourceState.READY && entry.getValue() > 0) ready = false;
        }
        if (ready) {
            System.out.println(label + " = " + observed);
        } else {
            if (problem != null) System.out.println(problem);
            System.out.println(label + " incomplete, observed = " + observed + ", sources = " + sources);
        }
    }
}
```

```text
matching symbol records = 1
BTF scalar observations = 1
nodes = 7
```

## Preparation helpers

These methods in `Examples.java` handle preparation, selection and terminal
outcomes. `only` expects exactly one resource of the requested type, as
in the supplied files. For zero or multiple matches, inspect `owner.attempts()`
and select the intended resource. A failed preparation or analysis stops
this example. Keep each owner open until all reads finish.

```java
static PreparedResources prepare(KernelSource source) {
    var outcome = KernelResources.prepare(source);
    if (outcome instanceof PreparationOutcome.Ready ready) return ready.resources();
    throw new IllegalStateException(outcome.toString());
}

static <T> T only(PreparedResources owner, Class<T> type) {
    var matches = owner.resources().stream().filter(type::isInstance)
            .collect(java.util.stream.Collectors.toList());
    if (matches.size() != 1) throw new IllegalStateException(owner.attempts().toString());
    return type.cast(matches.get(0));
}

static CombinedFactReport completed(ExtractionOutcome<CombinedFactReport> outcome) {
    if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
        return done.report();
    }
    throw new IllegalStateException(outcome.toString());
}
```

Next, [handle failures and conflicting candidates](../guides/reading-results.md)
or [reuse an Image across requests](../guides/reuse-image.md).
