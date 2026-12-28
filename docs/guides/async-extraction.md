# Show progress during extraction

**English** · [简体中文](async-extraction_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

This guide uses [unreleased APIs](../release-notes/unreleased.md). Version 1.0.0 does not include them.

Start extraction with `extractAsync` and share the returned `ExtractionTask` with the UI
and a background thread. The UI reads progress or requests cancellation.
The background thread waits for the report.

## Search two symbol tables together

This Java 17 example looks up `example_start` from the [first lookup](../tutorials/first-symbol.md).
Pass a System.map as `map` and saved kallsyms text as `symbols`. Both inputs use static virtual
addresses. Check that they come from the same kernel build. Declaring an
[address space](../reference/inputs.md#symbol-text) does not convert runtime addresses.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionOptions;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionTask;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

class AsyncLookup {
    private static final FactQuery.SymbolLookup QUERY =
            FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);

    static ExtractionTask start(ArtifactSource map, ArtifactSource symbols) {
        var sources = List.of(
                KernelSource.systemMap(map),
                KernelSource.kallsymsText(symbols, AddressSpace.STATIC_VIRTUAL));
        return KernelExtractors.extractAsync(sources, new ExtractionOptions(2), QUERY);
    }

    static String result(ExtractionTask task) throws InterruptedException {
        try (task) {
            var result = task.await().result(QUERY);
            if (!result.usable()) {
                return result.state().toString();
            }
            long bits = result.candidates().get(0).value().value().toBits();
            return "0x" + Long.toUnsignedString(bits, 16);
        }
    }
}
```

After calling `var task = AsyncLookup.start(map, symbols);`, return control to the UI.
Submission copies the source list and query array. The background task pins the bytes
for each read when it calls `openRead()`. To preserve the contents at submission time,
create [immutable snapshots](../../samples/first-symbol/common/example/FirstSymbol.java) first.

## Update the progress bar

Read one snapshot in your existing UI refresh callback. This example prints the two
display modes to the console.

```java
var progress = task.progress();
var total = progress.totalUnits();
if (total.isPresent()) {
    double fraction = (double) progress.completedUnits() / total.getAsLong();
    System.out.printf("%s %.0f%%%n", progress.stage(), fraction * 100);
} else {
    System.out.println(progress.stage());
}
```

| When | What to display |
|---|---|
| Preparing inputs without a total | Show the stage and an indeterminate progress bar. Use `sources()` to list the `kind()` and `state()` of each source. |
| The total is available | Set the bar to `fraction`. The fixed total includes preparation, analysis, reconciliation and cleanup. The percentage can stay still during a long step. |
| `state()` changes from `RUNNING` | Stop refreshing. Show the result or exception from the background thread. |

Reading a snapshot performs no input I/O and does not advance the task. Refreshes can skip
`revision()` values. To display a file name, use `inputIndex()` to find the first occurrence
of the source in your original list. Indexes start at zero.

## Wait for a result or cancel

Call `AsyncLookup.result(task)` on a background thread. When both tables contain the
example address, expect `0x1020`. A `SUCCEEDED` task produced a report. Check `usable()`
for each query before [reading candidates or investigating conflicts](reading-results.md).

- On a cancel button click, call `task.cancel()`. A return value of `true` means the task
  accepted the first request. Cleanup may still be in progress.
- After cleanup, `await()` returns the report or throws `KernelExtractionCancelledException`
  or `KernelExtractionException`. Interrupting the waiting thread raises `InterruptedException`
  and leaves the task running. In this example, exiting the `try` block also calls `close()`,
  which requests cancellation if still active and waits for cleanup.
- The library automatically closes the read leases it opens. Keep your own file descriptors
  open until **the whole task ends**. Other steps may still need a source marked `FINISHED`.
  Never wait for or close the task on the UI thread or inside a source callback.

## Limit parallel sources

By default, `extract` and `extractAsync` process independent sources concurrently up to the
smaller of the available processor count and four. `ExtractionOptions` accepts 1 through 32
and applies to one task. If a synchronous call must read inputs on the calling thread,
use `KernelExtractors.extract(sources, new ExtractionOptions(1), query)`.

The library prepares each distinct `KernelSource` object once. Within a task, it serializes
access to a shared `ArtifactSource`. If different objects share state that is unsafe to
access concurrently, isolate that state or set the limit to one. Coordinate access yourself
when sharing inputs across tasks.
