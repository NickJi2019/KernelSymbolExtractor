# Asynchronous extraction and progress

**English** · [简体中文](async-extraction_ZH.md) · [API index](../reference/api.md)

This guide describes the current-source API, not yet published to Maven. Existing blocking `extract` calls remain available. Both high-level synchronous and asynchronous entry points automatically run independent sources concurrently. Explicit `analyzePrepared`, external providers and streaming scans retain their blocking contracts.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;

// Use existing KernelSource and FactQuery values; configured extractors have the same API.
ExtractionTask task = KernelExtractors.extractAsync(sources, new ExtractionOptions(2), query);

// In the application's existing UI refresh callback:
ExtractionProgress p = task.progress();
if (p.totalUnits().isPresent()) {
    double fraction = (double) p.completedUnits() / p.totalUnits().getAsLong();
    // Render fraction and p.stage().
} else {
    // Render preparation status and an indeterminate indicator.
}

// A cancel action calls task.cancel() without waiting.
// Wait and close on the caller's background execution path, never inside the UI callback:
try (task) {
    var report = task.await();
    // Inspect report.result(query), including candidates and usability.
}
```

Default concurrency is the smaller of the CPU count and four. `maxParallelSources` accepts 1..32 and limits one task; callers control the number of simultaneous tasks. For synchronous calls, a limit of one runs all steps on the calling thread. Default parallel execution changes the thread used for source methods: do not rely on UI thread or caller ThreadLocal state.

Progress counts steps rather than estimating elapsed time. During preparation, `sources()` can show prepared roots. Once planning finishes, `totalUnits` is fixed and completed units increase monotonically, including preparation, provider steps, merging and cleanup. A long individual step does not offer a continuous percentage; show its active state with an indeterminate animation. Readers may skip revisions; snapshots are not an event log. Source `FINISHED` means analysis steps finished, while task terminal means internal resources have been cleaned up. `SUCCEEDED` means a report was produced, not that every requested fact is usable.

`cancel()` is nonblocking; true means only that the first request was accepted. `await()` waits for cleanup, then returns the same report or throws the existing named extraction/cancellation exception. Interrupting a waiter throws `InterruptedException` without cancelling the task. `close()` requests cancellation and waits for cleanup even if interrupted, restoring the interrupt flag afterwards; it only rethrows cleanup failure. Tasks clean themselves up without requiring close or garbage collection.

Keep source backing resources available until task terminal. Submission copies source lists and query arrays but does not read input: bytes are pinned when background `openRead()` runs. Callers needing submission-time snapshots must supply stable sources. The library closes its leases, not caller-owned PFDs or source containers. Repeating the same `KernelSource` object prepares it once. Different descriptors using the same `ArtifactSource` are serialized within a task. Distinct sources sharing unsafe external state need caller isolation or concurrency one; sharing a source across tasks also requires caller coordination.

Dependent stages wait for their evidence. Final reports retain stable input/provider order, all candidates and conflicts. A parallel hard failure stops remaining work, so the observed failure subset can differ from a serial first error. Cleanup errors retain priority over ordinary extraction errors. Sources must honor the existing bounded I/O and interrupt contract; the library cannot forcibly kill a permanently blocked thread or announce cancellation before cleanup.
