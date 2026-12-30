# Extract in the background and show progress

**English** · [简体中文](async-extraction_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

These APIs are available since [1.1.0](../release-notes/1.1.0.md).

## Switch from a blocking call

Keep the query from the [first lookup](../tutorials/first-symbol.md). Here `source` is the
`KernelSource` created with the file path or buffer; keep that input stable until the task ends.
Replace `var report = KernelExtractors.extract(source, query);` with this line.

```java
var task = KernelExtractors.extractAsync(source, query);
```

Keep the task. Read progress when the UI refreshes.

```java
var progress = task.progress();
```

Wait for the report on a background thread. This call can throw `InterruptedException`.

```java
var report = task.await();
```

If you only need parallel reads, keep using synchronous `extract`. Both entry points
[schedule independent sources automatically](#process-several-sources-together).

## Show progress in the UI

Call `progress()` once per refresh. Update both the bar and its label from that snapshot.
Reading it performs no input I/O. A task can finish before the first refresh or fail before
the total is known. Check `state()` before calculating a percentage.

This Java 17 method uses `io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionProgress`.

```java
static String status(ExtractionProgress p) {
    return switch (p.state()) {
        case SUCCEEDED -> "100%";
        case REJECTED -> "Rejected";
        case FAILED -> "Failed";
        case CANCELLED -> "Cancelled";
        case RUNNING -> {
            if (p.cancellationRequested()) yield "Cancelling";
            if (p.totalUnits().isEmpty()) yield p.stage().name();
            double ratio = (double) p.completedUnits() / p.totalUnits().getAsLong();
            yield p.stage() + " " + Math.min(99, (int) (100 * ratio)) + "%";
        }
    };
}
```

Ordinary extraction locates embedded kallsyms during analysis only when needed. Input preparation failures take precedence. Read failures during discovery belong to analysis. Symbol analysis counts as one step per Image, with independent evidence from each table. Explicit `prepare` still discovers tables during preparation.

- **During preparation**, show the stage and an indeterminate bar. Once known, the fixed total
  includes preparation, analysis, reconciliation and cleanup. Steps vary in duration, so the
  percentage cannot predict time remaining.
- **For each source** in `progress.sources()`, use its zero-based `inputIndex()` to find its first
  position in the submitted list. Show the name you assigned to that input and its `state()`. Its `completedSteps()` and `totalSteps()`
  cover only its own analysis. Summing these counts misses shared work.
- **At completion**, stop refreshing as soon as the state leaves `RUNNING`. Cap the running
  display at 99%, even at 200 of 201 steps. Reserve 100% for success.

See [progress in an Android UI](../tutorials/android.md#show-progress-in-the-ui).

## Wait for the report

Call `await()` in the background and handle or declare `InterruptedException`. On success, check `report.result(query).usable()` for each
query. A `SUCCEEDED` task produced a report. See [reading results](reading-results.md#did-the-call-return-a-report)
for startup failures, interrupted waits and unavailable answers.

## Cancel a running task

Call `task.cancel()` from the cancel button. It returns immediately, with `true` for the first
accepted request. Disable the button and show “Cancelling”. Cleanup can still fail, so check
the final state.

Interrupting a waiting thread only ends that wait. To stop extraction when leaving a screen,
also call `cancel()`. Check that a task is still current before updating the UI so a late
result cannot overwrite a newer one.

## Process several sources together

Run [AsyncLookup.java](../../samples/first-symbol/async/java/example/AsyncLookup.java) from the
repository root with JDK 21. It looks up the address of `example_start` in
[System.map](../../samples/first-symbol/shared/System.map) and the size of `sample` in
[types.btf](../../samples/first-symbol/shared/types.btf).

```sh
./gradlew -q :engine:runAsyncExample
```

```text
0x1020
8
```

Submit both sources and queries together. The library schedules independent sources
automatically. Check that your own inputs come from the same kernel build.

```java
var task = KernelExtractors.extractAsync(sources, symbol, size);
var report = task.await();
```

Check `report.result(symbol)` and `report.result(size)` separately.
Try `./gradlew -q :engine:runAsyncExample --args='missing sample'`.
The symbol query reports `symbol.not_found` and the type size is still `8`.

To wait directly, call `KernelExtractors.extract(sources, symbol, size)`.

## Limit parallel sources

The default limit is the smaller of the available processor count and four. To change it,
pass `api.execution.ExtractionOptions` with a limit from 1 to 32. Each task has its own limit.

| Goal | Call |
|---|---|
| Process inputs sequentially on the calling thread | `KernelExtractors.extract(sources, new ExtractionOptions(1), query)` |
| Process inputs sequentially in the background | `KernelExtractors.extractAsync(sources, new ExtractionOptions(1), query)` |

The library prepares each distinct `KernelSource` object at most once. A source unused by the queries and their dependencies stays unopened. Its progress entry retains its first input index and goes directly to `FINISHED` with zero analysis steps. Each reader has its own cursor.
Source declarations are not merged by equal paths or equal bytes. Keep shared contents stable
and coordinate access yourself when sharing inputs across tasks.

## When to release inputs

Follow the [input lifetime table](../reference/inputs.md#when-can-i-change-or-release-inputs): wait until the whole task
finishes cleanup and becomes terminal before changing or releasing input. A source marked `FINISHED` may still be used
by another step. `cancel()` requests cancellation; it is not a release signal.

If you need to stop early and wait for cleanup, call `task.close()` in the background.
It requests cancellation if still active and waits for cleanup. Returning from `try (task)`
immediately after registering a UI callback closes the task right away.
Never call `await()` or `close()` on the UI thread or inside a source callback.
