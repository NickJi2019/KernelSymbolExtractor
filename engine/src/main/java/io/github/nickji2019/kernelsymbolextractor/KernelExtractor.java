/*
 * Provides a compact facade for extracting facts from kernel sources.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;

/** Immutable explicit rule configuration. Each extraction owns and closes its own resources. */
public final class KernelExtractor {
    private final CodeRuleSet rules;

    /** Creates an extractor configured with the supplied code rules. */
    KernelExtractor(CodeRuleSet rules) {
        this.rules = rules;
    }

    /**
     * Extracts requested facts from one kernel source.
     *
     * @param source kernel source to analyze
     * @param queries fact queries
     * @return combined fact report containing the results for the requested facts
     */
    public CombinedFactReport extract(KernelSource source, FactQuery<?>... queries) {
        return extract(java.util.Collections.singletonList(source), queries);
    }

    /**
     * Applies the configured rules and waits for the combined report. Independent sources
     * may run concurrently under {@link ExtractionOptions#defaults()}.
     *
     * @param sources kernel sources
     * @param queries fact queries
     * @return combined fact report containing the results across the supplied sources
     */
    public CombinedFactReport extract(
            List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules, sources, queries);
    }

    /** Blocks until cleanup with the supplied concurrency limit.
     * Set the limit to one to keep source access on the calling thread.
     * @param sources selected sources
     * @param options concurrency options
     * @param queries requested facts
     * @return terminal report, after cleanup
     */
    public CombinedFactReport extract(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules, sources, options, queries);
    }

    /** Starts background extraction without waiting for input I/O.
     * Keep the source available until the task ends.
     * @see #extractAsync(List, ExtractionOptions, FactQuery...)
     * @param source selected source
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public ExtractionTask extractAsync(KernelSource source, FactQuery<?>... queries) {
        return extractAsync(java.util.Collections.singletonList(source), queries);
    }

    /** Processes independent sources in the background using {@link ExtractionOptions#defaults()}.
     * @see #extractAsync(List, ExtractionOptions, FactQuery...)
     * @param sources source references copied before return, with bytes read in the background
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public ExtractionTask extractAsync(List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractAsync(sources, ExtractionOptions.defaults(), queries);
    }

    /** Starts background extraction with a per-task limit. The task copies source references
     * and queries on submission. Each read pins its bytes when the source opens.
     * Keep inputs available until the task ends. After startup, observe execution failures
     * with {@link ExtractionTask#await()}.
     *
     * @throws io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException if arguments are invalid
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException if the submitting thread is interrupted
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException if the coordinator cannot start
     * @param sources selected sources
     * @param options concurrency limit
     * @param queries requested facts
     * @return task with progress, cancellation and blocking result access
     */
    public ExtractionTask extractAsync(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        return KernelExtractors.extractAsyncConfigured(rules, sources, options, queries);
    }

    /**
     * Configured coordinator; analyzePrepared borrows resources without taking their ownership.
     *
     * @return kernel analyzer used by this extractor
     */
    public KernelAnalyzer analyzer() {
        return new KernelAnalyzer(rules);
    }
}
