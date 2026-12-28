package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/** Per-task concurrency limit, not a global memory budget.
 * @param maxParallelSources maximum simultaneously executing source groups, from 1 through 32
 */
public record ExtractionOptions(int maxParallelSources) {
    /** Validates the concurrency limit. */
    public ExtractionOptions {
        if (maxParallelSources < 1 || maxParallelSources > 32)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "maxParallelSources");
    }
    /** Returns a conservative CPU-based default capped at four source groups.
     * @return default options
     */
    public static ExtractionOptions defaults() {
        return new ExtractionOptions(Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors())));
    }
}
