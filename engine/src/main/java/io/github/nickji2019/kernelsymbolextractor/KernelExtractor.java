package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

/**
 * Immutable structural-rule configuration for blocking kernel fact extraction.
 * Each call prepares the selected sources, analyzes the requested facts, and closes resources
 * acquired by that call before it returns. A rule description does not establish that a real
 * kernel image contains the described structure.
 */
public final class KernelExtractor {
    private final CodeRuleSet rules;
    KernelExtractor(CodeRuleSet rules) { this.rules = java.util.Objects.requireNonNull(rules); }
    /**
     * Extracts facts from one caller-selected source.
     *
     * @param source selected source route and byte source
     * @param queries facts to request
     * @return the final report, which may contain incomplete or unavailable fact results
     * @throws KernelExtractionException if preparation, analysis, or cleanup has a hard failure
     * @throws KernelExtractionCancelledException if the call is cancelled
     */
    public CombinedFactReport extract(KernelSource source, FactQuery<?>... queries) {
        return extract(java.util.Collections.singletonList(source), queries);
    }
    /**
     * Extracts facts from caller-selected sources in list order as one blocking call. The caller
     * is responsible for selecting sources that belong to the intended analysis target.
     *
     * @param sources source routes to prepare and analyze
     * @param queries facts to request
     * @return the final report, which may contain incomplete or unavailable fact results
     * @throws KernelExtractionException if preparation, analysis, or cleanup has a hard failure
     * @throws KernelExtractionCancelledException if the call is cancelled
     */
    public CombinedFactReport extract(List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules, sources, queries);
    }
}
