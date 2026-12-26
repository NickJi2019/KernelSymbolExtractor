# Map an Image for initialized data

Start inside the [open Image owner](reuse-image.md). Supply an
`AnalysisRequest request` for initialized data and a `UInt64 textImageOffset`
giving the byte position of `_text` in the decoded Image. A virtual address
or an offset into the compressed boot container uses a different coordinate
system. Obtain the mapping from independently known image layout information.

```java
var offsets = new java.util.IdentityHashMap<Arm64Image, UInt64>();
offsets.put(image, textImageOffset);
var outcome = KernelExtractors.analyzer().analyzePrepared(
    request, List.of(image), offsets, List.of());
```

Use the same Image instance in the map and the request's resource list.
An unmapped Image still contributes BTF and symbol information but skips
static data analysis. If you need separate BTF or symbol views, include
them in that list and keep their owners open as well.

Check [each result](reading-results.md) before using it. Missing or conflicting
dependencies can leave an object without a usable value.
