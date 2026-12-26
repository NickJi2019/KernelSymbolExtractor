package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

/** Immutable explicit rule configuration. Each extraction owns and closes its own resources. */
public final class KernelExtractor {
    private final CodeRuleSet rules;
    KernelExtractor(CodeRuleSet rules) { this.rules=rules; }
    public CombinedFactReport extract(KernelSource source,FactQuery<?>... queries) {
        return extract(java.util.Collections.singletonList(source),queries);
    }
    public CombinedFactReport extract(List<? extends KernelSource> sources,FactQuery<?>... queries) {
        return KernelExtractors.extractConfigured(rules,sources,queries);
    }
    /** Configured coordinator; analyzePrepared borrows resources without taking their ownership. */
    public KernelAnalyzer analyzer() { return new KernelAnalyzer(rules); }
}
