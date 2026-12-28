package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/** Limits independent source groups in one call. Multiple tasks have separate limits.
 * A limit of one runs all steps on the calling thread for synchronous extraction
 * and on the background coordinator for asynchronous extraction.
 * Descriptors sharing one artifact source are processed serially within a task.
 * @param maxParallelSources maximum simultaneously executing source groups, from 1 through 32
 * @since 1.1.0
 */
public record ExtractionOptions(int maxParallelSources) {
    /** Validates the concurrency limit. */
    public ExtractionOptions {
        if (maxParallelSources < 1 || maxParallelSources > 32)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "maxParallelSources");
    }
    /** Uses the number of available processors, with a minimum of one and a maximum of four.
     * @return default options
     */
    public static ExtractionOptions defaults() {
        return new ExtractionOptions(Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors())));
    }
}
