package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Final caller-selected fact resolution after report reconciliation. */
public final class MergedReport implements ExtractionReport {
    private final ExtractionRequestSet request;
    private final ExtractorBuildIdentity producer;
    private final Map<String, DerivedFactResult> facts;
    private final List<ProviderReport> providers;

    public MergedReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            Map<String, DerivedFactResult> facts, List<ProviderReport> providers) {
        this.request = ModelSupport.require(request, "request");
        this.producer = ModelSupport.require(producer, "producer");
        ModelSupport.require(facts, "facts");
        if (facts.size() > ModelSupport.PUBLIC_LIST_HARD_MAX)
            throw new ModelConstructionException(ModelConstructionException.Reason.COLLECTION_HARD_LIMIT, "facts");
        LinkedHashMap<String, DerivedFactResult> ordered = new LinkedHashMap<>();
        facts.forEach((key, value) -> ordered.put(ModelSupport.requireFactKey(key, "facts.key"),
                ModelSupport.require(value, "facts.value")));
        this.facts = Collections.unmodifiableMap(ordered);
        this.providers = ModelSupport.copyList(providers, "providers");
    }
    public ExtractionRequestSet request() { return request; }
    public ExtractorBuildIdentity producer() { return producer; }
    public Map<String, DerivedFactResult> facts() { return facts; }
    public DerivedFactResult fact(String key) { return facts.get(key); }
    public List<ProviderReport> providers() { return providers; }
}
