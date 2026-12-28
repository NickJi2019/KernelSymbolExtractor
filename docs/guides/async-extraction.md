# Extract in the background and show progress

**English** · [简体中文](async-extraction_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

This guide uses [unreleased APIs](../release-notes/unreleased.md). Version 1.0.0 does not include them.

## Switch from a blocking call

Keep the query from the [first lookup](../tutorials/first-symbol.md). Here `source` is the
`KernelSource` created by calling `KernelSource.systemMap(map)` on the input snapshot.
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

- **During preparation**, show the stage and an indeterminate bar. Once known, the fixed total
  includes preparation, analysis, reconciliation and cleanup. Steps vary in duration, so the
  percentage cannot predict time remaining.
- **For each source** in `progress.sources()`, use its zero-based `inputIndex()` to find the file
  name in your list and `state()` to show its status. Its `completedSteps()` and `totalSteps()`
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

Run this method body on a background thread. Use the [first lookup's snapshot helper](../../samples/first-symbol/common/example/FirstSymbol.java)
to supply [System.map](../../samples/first-symbol/shared/System.map) as `ArtifactSource map`
and [types.btf](../../samples/first-symbol/shared/types.btf) as `ArtifactSource btf`.
Keep the first lookup's imports and add `java.util.List` and
`io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget`.
Handle or declare `InterruptedException`.

```java
var sources = List.of(KernelSource.systemMap(map),
        KernelSource.sysfsBtf(btf, BtfTarget.AARCH64_LE));
var symbol = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var size = FactQuery.typeSize("sample");
var task = KernelExtractors.extractAsync(sources, symbol, size);
var report = task.await();
var address = report.result(symbol);
var bytes = report.result(size);
if (address.usable() && bytes.usable()) {
    long bits = address.candidates().get(0).value().value().toBits();
    System.out.println("0x" + Long.toUnsignedString(bits, 16));
    System.out.println(bytes.candidates().get(0).value().value().toUnsignedString());
}
```

Expect `0x1020` and `8` on separate lines. Check that your own inputs come from the same kernel build.
To wait directly, replace the start and wait lines with `var report = KernelExtractors.extract(sources, symbol, size);`.

The [runnable Java test](../../samples/java-consumer/src/test/java/io/github/nickji2019/kernelsymbolextractor/sample/AsyncExtractionTest.java)
checks concurrent reads from two independent sources, progress, cleanup and agreement with the
synchronous result. Follow the [build prerequisites](../../CONTRIBUTING.md), make JDK 17 available to Gradle and run these commands
from the repository root. The version is for local testing only.

```sh
version=1.1.0-async-docs.1
./gradlew :engine:publishAllPublicationsToConsumerRepository -PVERSION_NAME="$version"
./gradlew -p samples/java-consumer -PkseVersion="$version" \
    -PstagedRepository="$PWD/build/consumer-repository" test --tests '*AsyncExtractionTest'
```

## Limit parallel sources

The default limit is the smaller of the available processor count and four. To change it,
pass `api.execution.ExtractionOptions` with a limit from 1 to 32. Each task has its own limit.

| Goal | Call |
|---|---|
| Process inputs sequentially on the calling thread | `KernelExtractors.extract(sources, new ExtractionOptions(1), query)` |
| Process inputs sequentially in the background | `KernelExtractors.extractAsync(sources, new ExtractionOptions(1), query)` |

The library prepares each distinct `KernelSource` object once and serializes access to a shared
`ArtifactSource` within a task. If different objects share state that is unsafe to access concurrently,
isolate that state or set the limit to one. Coordinate access yourself when sharing inputs across tasks.

## When to release inputs

Submission copies the source list and query array. The background task pins the bytes for
each read at `openRead()`. Take a snapshot first if you need the contents at submission time.

The task automatically releases the resources it acquires. Keep your own file descriptors open
until **the whole task ends**. Other steps may still use a source marked `FINISHED`.

If you need to stop early and wait for cleanup, call `task.close()` in the background.
It requests cancellation if still active and waits for cleanup. Returning from `try (task)`
immediately after registering a UI callback closes the task right away.
Never call `await()` or `close()` on the UI thread or inside a source callback.
