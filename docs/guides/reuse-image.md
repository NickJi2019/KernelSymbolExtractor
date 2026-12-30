# Run two requests over one boot image

**English** · [简体中文](reuse-image_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

For a single call, use [the direct boot image example](../tutorials/extraction.md#boot-image).

This example retains [`KernelResources.prepare`](prepared-resources.md), deprecated in 1.1.0. Both requests borrow the same selected Image. Close the owner after the second request or an early exit.

Use this when the second request is decided separately from the first.
For a known batch, use [one direct request](reading-results.md#query-several-facts).

See [ImageQueries.java](../../samples/first-symbol/common/example/ImageQueries.java) for imports and the complete
`inspectType` method.

Supply a stable `ByteBuffer source` for a boot v3/v4 image containing BTF.
The first request checks the size of a type. Only if that succeeds does the
second request fetch its layout. Preparation handles raw,
gzip and legacy LZ4 Image payloads. For a standalone Image, substitute
`KernelSource.arm64Image(source)`.

```java
var preparation = KernelResources.prepare(KernelSource.androidBoot(source));
if (!(preparation instanceof PreparationOutcome.Ready ready)) {
    System.err.println(preparation);
    return;
}
try (var owner = ready.resources()) {
    var images = owner.resources().stream()
            .filter(Arm64Image.class::isInstance)
            .map(Arm64Image.class::cast)
            .collect(java.util.stream.Collectors.toList());
    if (images.size() != 1) {
        System.err.println(owner.attempts());
        return;
    }
    var image = images.get(0);
    var analyzer = KernelExtractors.analyzer();
    var size = FactQuery.typeSize("timespec64");
    var first = analyzer.analyzePrepared(AnalysisRequest.of(size), List.of(image));
    if (!(first instanceof ExtractionOutcome.Completed<CombinedFactReport> initial)) {
        System.err.println(first);
        return;
    }
    var answer = initial.report().result(size);
    if (!answer.usable()) {
        System.err.println(answer.state());
        return;
    }
    System.out.println(answer.candidates().get(0).value().value().toUnsignedString());
    var layout = FactQuery.structLayout("timespec64");
    var second = analyzer.analyzePrepared(AnalysisRequest.of(layout), List.of(image));
    if (second instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
        var details = done.report().result(layout);
        if (details.usable()) {
            System.out.println(details.candidates().get(0).value());
        } else {
            System.err.println(details.state());
        }
    } else {
        System.err.println(second);
    }
}
```

Both calls borrow the same prepared bytes. Each call produces its own
[report](reading-results.md). Reuse does not imply cached query results.
For initialized data, also [supply the Image mapping](initialized-data.md).
