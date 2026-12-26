# Run two requests over one boot image

Use this when the second request is decided separately from the first.
For a known batch, use [one direct request](reading-results.md#query-several-facts).

Supply a stable `ArtifactSource source` for a boot v3/v4 image and two
`AnalysisRequest` objects, `first` and `second`. Preparation handles raw,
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
            .filter(Arm64Image.class::isInstance).map(Arm64Image.class::cast).toList();
    if (images.size() != 1) {
        System.err.println(owner.attempts());
        return;
    }
    var image = images.get(0);
    var analyzer = KernelExtractors.analyzer();
    for (var request : List.of(first, second)) {
        var result = analyzer.analyzePrepared(request, List.of(image));
        if (result instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
            System.out.println(done.report());
        } else {
            System.err.println(result);
            return;
        }
    }
}
```

Both calls borrow the same prepared bytes. Each call produces its own
[report](reading-results.md). Reuse does not imply cached query results.
For initialized data, also [supply the Image mapping](initialized-data.md).
