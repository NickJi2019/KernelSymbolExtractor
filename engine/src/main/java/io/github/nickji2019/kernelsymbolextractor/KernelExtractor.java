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
     * Extracts requested facts across the supplied kernel sources.
     *
     * @param sources kernel sources
     * @param queries fact queries
     * @return combined fact report containing the results across the supplied sources
     */
    public CombinedFactReport extract(
            List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules, sources, queries);
    }

    /** Extracts sources with a per-call concurrency limit.
     * @param sources selected sources
     * @param options concurrency options
     * @param queries requested facts
     * @return terminal report, after cleanup
     */
    public CombinedFactReport extract(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules, sources, options, queries);
    }

    /** Starts an extraction without waiting for input I/O.
     * @param source selected source
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public ExtractionTask extractAsync(KernelSource source, FactQuery<?>... queries) {
        return extractAsync(java.util.Collections.singletonList(source), queries);
    }

    /** Starts an extraction with the default concurrency limit.
     * @param sources selected sources, snapshotted before return
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public ExtractionTask extractAsync(List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractAsync(sources, ExtractionOptions.defaults(), queries);
    }

    /** Starts an extraction; keep source backing resources available until task terminal.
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
