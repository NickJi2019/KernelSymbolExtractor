# Read a report

Keep the query you passed to `extract`. Use `report.result(query)` to
retrieve its typed answer. Test `usable()` separately for each query.

## Did the call return a report?

| Entry point | Outcome | What to do |
|---|---|---|
| Direct `extract` | `ModelConstructionException` during argument validation | Correct the request, for example an empty query list. |
| Direct `extract` | `KernelExtractionCancelledException` | Stop the operation. An already interrupted thread can take this path. |
| Direct `extract` | `KernelExtractionException` | Inspect the phase and failure details. Cleanup failure takes priority and can carry an earlier failure as a suppressed exception. |
| `analyzePrepared` | `Rejected`, `Failed` or `Cancelled` | Handle the terminal outcome without reading a report. Close the resources you prepared even on cancellation. |
| Direct return or analyzer `Completed` | Report available | Check each query separately using the table below. |

An input read failure can appear in a report. Catching exceptions alone will
miss these failures. Conversely, a direct call that throws has no report.

## Query several facts

This method body assumes `btf` is an AArch64 little-endian BTF snapshot
provided as an `ArtifactSource`. Import `KernelExtractors`, `FactQuery` and
`KernelSource` as in [FirstSymbol](../tutorials/first-symbol.md), plus
`io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget`.

```java
var size = FactQuery.typeSize("timespec64");
var layout = FactQuery.structLayout("timespec64");
var source = KernelSource.sysfsBtf(btf, BtfTarget.AARCH64_LE);
var report = KernelExtractors.extract(source, size, layout);

var answer = report.result(size);
if (answer.usable()) {
    var bytes = answer.candidates().get(0).value().value();
    System.out.println(bytes.toUnsignedString() + " bytes");
}
System.out.println(report.result(layout).state());
```

A kernel can omit this type. Substitute a type present in your input.
To include several sources, pass `java.util.List.of(first, second)` as the
first argument to `extract`. Verify that the inputs describe the same kernel
before combining them. KSE does not check that relationship.

## When an answer is unavailable

| Observation | How to interpret it |
|---|---|
| `usable()` | One complete answer satisfies the query's verification policy. |
| `VALUE` with `usable() == false` | Inspect completeness and the candidate's policy result. |
| `CONFLICT` | Compare all candidate values and their evidence. List order does not rank them. |
| `NO_CANDIDATE` | Check the name, input contents and address space. Do not substitute zero. |
| `UNSUPPORTED` | Check the [source and query pairing](../reference/inputs.md). |
| `PARTIAL` or `complete() == false` | Some analysis could not finish. Retain available evidence for diagnosis. |
| `FAILED` or `INVALID` | Review the report diagnostics and input before retrying. |

For example, inspect each candidate's evidence level even when the query
does not yield a usable answer.

```java
for (var candidate : answer.candidates()) {
    System.out.println(candidate.value().value().toUnsignedString()
            + " bytes, evidence=" + candidate.evidenceLevel()
            + ", policy satisfied=" + candidate.policySatisfied());
}
```
