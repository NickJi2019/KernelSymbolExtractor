# Read a report

**English** · [简体中文](reading-results_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Keep the query you passed to `extract`. Use `report.result(query)` to
retrieve its typed answer. Test `usable()` separately for each query.

## When can I take the value?

Since 1.1.0, Code can stop with sufficient local support. Check `complete()` as an additional requirement if your application needs exhaustive coverage.

| `state()` | `complete()` | `usable()` | Action |
|---|---|---|---|
| `VALUE` | true | true | Use the value |
| `VALUE` | false | true | Use the local inference and retain its coverage flag |
| `VALUE` | true | false | Check the candidate policy |
| `VALUE` | false | false | Inspect evidence, dependencies and gaps |
| `CONFLICT` | — | false | Inspect competing values and supporting facts |
| `NO_CANDIDATE` | false | false | Inspect incomplete attempts before inferring absence |
| `NO_CANDIDATE` | true | false | Inspect misses without substituting zero |

`candidate.policySatisfied()` checks the evidence threshold alone. `result.usable()` decides whether the raw answer can be used. `report.output(query).outputUsable()` follows that decision by default. `report.output(query, true)` separately evaluates [automatic selection](cli.md) and can offer an output while retaining the conflict.

## Did the call return a report?

| Entry point                           | Outcome                                                 | What to do                                                                                                                        |
|---------------------------------------|---------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| Direct `extract`                      | `ModelConstructionException` during argument validation | Correct the request, for example an empty query list.                                                                             |
| Direct `extract`                      | `KernelExtractionCancelledException`                    | Stop the operation. An already interrupted thread can take this path.                                                             |
| Direct `extract`                      | `KernelExtractionException`                             | Inspect the phase and failure details. Cleanup failure takes priority and can carry an earlier failure as a suppressed exception. |
| [Start async extraction](async-extraction.md) (since 1.1.0) | `ModelConstructionException`, `KernelExtractionCancelledException` or `KernelExtractionException` | No task was returned. Check arguments, the submitting thread's interrupt status or startup failure details, respectively. |
| `task.await()` | `InterruptedException` | This wait was interrupted. Wait again or explicitly cancel the task. |
| `task.await()` | `KernelExtractionCancelledException` or `KernelExtractionException` | The task ended without a report. Distinguish cancellation from failure and inspect the phase and reason. |
| `task.await()` returns a report | `SUCCEEDED` | Check `report.result(query).usable()` for each query. |
| `analyzePrepared`                     | `Rejected`, `Failed` or `Cancelled`                     | Handle the terminal outcome without reading a report. Close the resources you prepared even on cancellation.                      |
| Direct return or analyzer `Completed` | Report available                                        | Check each query separately using the table below.                                                                                |

An input read failure can appear in a report. Catching exceptions alone will
miss these failures. Conversely, a direct call that throws has no report.

## Why did I get NO_CANDIDATE?

Check `complete()` and `attempts()` even when `diagnostics()` is empty.
Run both commands from the checkout. The first deliberately passes a DTB
to the boot reader. The second queries missing names in a valid boot file.

```sh
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/board.dtb other missing'
./gradlew -q -p samples/first-symbol/java run --args='boot ../shared/boot.img other missing'
```

Both reports contain two `NO_CANDIDATE` results. The reasons tell you
what to do next.

| Input and query | Complete | Attempt and reason | Action |
|---|---|---|---|
| DTB as boot, either query | false | `NO_INPUT input.boot_corrupt` | Check the file and input factory. |
| Boot, symbol `other` | false | `UNAVAILABLE symbol.no_table` | Supply a matching symbol map. |
| Boot, type `missing` | true | `MISS btf.not_found` | Check the type name in this build. |
| System.map, absent name | true | `MISS symbol.not_found` | Check the spelling and selected map. |

If the file cannot be opened, the file-backed example reports
`PREPARATION resource.open_failed` and exits with an error. Check the
resolved path and read access. No report is available in that case.

For a returned result, inspect `attempt.state()` and `attempt.reason().value()` as in the
[first lookup](../tutorials/first-symbol.md#check-the-result). No formatting helper is required.
A missing answer for one query does not invalidate the others.

## Query several facts

This method body assumes `btf` is an AArch64 little-endian BTF snapshot
provided as a `ByteBuffer`. Import `KernelExtractors`, `FactQuery` and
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

| Observation                      | How to interpret it                                                                                                       |
|----------------------------------|---------------------------------------------------------------------------------------------------------------------------|
| `usable()`                       | One answer meets policy and evidence requirements; [qualified local Code support](../reference/code-rules.md#evidence) may have incomplete coverage since 1.1.0.                                                            |
| `VALUE` with `usable() == false` | Inspect completeness and the candidate's policy result.                                                                   |
| `CONFLICT`                       | Check supporting facts too. A dependency can conflict even with zero or one direct candidate. Order does not rank values. |
| `NO_CANDIDATE`                   | Check [attempt reasons](#why-did-i-get-no_candidate) and completeness. Do not substitute zero.                                                 |
| `UNSUPPORTED`                    | Check the [source and query pairing](../reference/inputs.md).                                                             |
| `PARTIAL`                        | The ordinary candidate list is empty. Inspect recovered observations and damage details.                                  |
| `complete() == false`            | Coverage is incomplete for the query or a dependency. Check this independently of state.                                  |
| `FAILED` or `INVALID`            | Review the report diagnostics and input before retrying.                                                                  |

If a unique answer fails the policy, check [how evidence is counted](../reference/evidence-and-verification.md)
before requesting more sources.

## Diagnose a result

Use `state()`, `usable()` and the structured diagnostic codes for program
logic. The printed representation of an object is for inspection and may
change across versions.

Continue with `answer` from the type-size example. A damaged source can
contribute recovered observations alongside ordinary results from another
source. Keep those observations separate when reporting a usable value.

```java
System.out.println(answer.state() + " complete=" + answer.complete());
answer.attempts().forEach(System.out::println);
answer.diagnostics().forEach(System.out::println);
for (var recovered : answer.recoveredCandidates()) {
    System.out.println(recovered.value() + " damage=" + recovered.damage());
}
for (var dependency : answer.supportingFacts()) {
    var support = dependency.result();
    System.out.println(dependency.query() + " -> " + support.state());
    support.candidates().forEach(System.out::println);
    support.diagnostics().forEach(System.out::println);
}
for (var candidate : answer.candidates()) {
    System.out.println(candidate.value().value().toUnsignedString()
            + " bytes, evidence=" + candidate.evidenceLevel()
            + ", policy satisfied=" + candidate.policySatisfied());
}
```

A synchronous call cleans up its resources before returning; an unusable result does not mean the input is still in use.
For asynchronous tasks and explicit preparation, see the [input lifetime table](../reference/inputs.md#when-can-i-change-or-release-inputs).
