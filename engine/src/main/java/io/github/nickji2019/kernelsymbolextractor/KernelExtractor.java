/*
 * Provides a compact facade for extracting facts from kernel sources.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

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

    /**
     * Configured coordinator; analyzePrepared borrows resources without taking their ownership.
     *
     * @return kernel analyzer used by this extractor
     */
    public KernelAnalyzer analyzer() {
        return new KernelAnalyzer(rules);
    }
}
