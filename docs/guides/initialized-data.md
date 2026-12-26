# Map an Image for initialized data

**English** · [简体中文](initialized-data_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Start with the [runnable boot image and System.map example](../tutorials/extraction.md#initialized-data).
It reads `sample_default.counter` and prints `90`. The variant below uses a
single Image that must contain both the BTF layout and the symbol table.

## Use an Image with embedded symbols

See [ImageQueries.java](../../samples/first-symbol/common/example/ImageQueries.java) for the complete `inspectObject`
method.
Inside the [open Image owner](reuse-image.md), immediately after selecting
`image`, replace the type queries with the block below. The object lookup
does not depend on the example's `timespec64` lookup.

Supply a `UInt64 textImageOffset`
giving the byte position of `_text` in the decoded Image. A virtual address
or an offset into the compressed boot container uses a different coordinate
system. Obtain the mapping from independently known image layout information.

```java
var object = FactQuery.initializedObject("init_smoke", "smoke");
var objectLayout = FactQuery.structLayout("smoke");
var symbol = FactQuery.symbol("init_smoke", AddressSpace.TEXT_RELATIVE);
var request = AnalysisRequest.of(objectLayout, symbol, object);
var offsets = new java.util.IdentityHashMap<Arm64Image, UInt64>();
offsets.put(image, textImageOffset);
var outcome = KernelExtractors.analyzer().analyzePrepared(
    request, List.of(image), offsets, List.of());
if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
    var result = done.report().result(object);
    if (result.usable()) {
        var decoded = result.candidates().get(0).value();
        decoded.value().members().forEach(System.out::println);
    } else {
        System.err.println(result.state());
        result.supportingFacts().forEach(System.err::println);
    }
} else {
    System.err.println(outcome);
}
```

Use the same Image instance in the map and the request's resource list.
An unmapped Image still contributes BTF and symbol information but skips
static data analysis. If you need separate BTF or symbol views, include
them in that list and keep their owners open as well.

Check [each result](reading-results.md) before using it. Missing or conflicting
dependencies can leave an object without a usable value.

## Check the mapping with a synthetic object

The [Java consumer test](../../samples/java-consumer/src/main/java/io/github/nickji2019/kernelsymbolextractor/sample/JavaConsumerSmoke.java)
runs `verifyPreparedStaticDataFacade()`. It supplies the layout and symbol
reports explicitly so the test does not need a real kernel.

| Input                                        | Test value                                  |
|----------------------------------------------|---------------------------------------------|
| Decoded Image                                | 256 bytes, with byte 64 set to `0x5a`       |
| Position of `_text`                          | Byte 0                                      |
| Position of `init_smoke` relative to `_text` | 64 bytes                                    |
| Layout of `smoke`                            | One unsigned byte named `value` at offset 0 |

The member is at byte 0 + 64 + 0. The test checks that the decoded integer
is 90. Its precomputed dependencies go to `extractStaticData` directly.
The analyzer example above instead needs sources containing the symbol and
type. A 256-byte test Image alone cannot supply either dependency.
