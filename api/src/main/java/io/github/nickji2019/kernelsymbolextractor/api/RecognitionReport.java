package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator;
import io.github.nickji2019.kernelsymbolextractor.api.internal.RequestContractValidator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One completed blocking recognition, with original provider reports as provenance owner. */
public final class RecognitionReport implements CandidateFactReport {
    private final ExtractionRequestSet request;
    private final ExtractorBuildIdentity producer;
    private final Map<String, CandidateResult<FactValue>> facts;
    private final List<ProviderAttempt> attempts;
    private final List<SourceAttempt> sources;
    private final List<ProviderReport> providers;

    public RecognitionReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            List<ProviderAttempt> attempts) {
        this(request, producer, projectChecked(request, producer, attempts), attempts,
                sourcesFrom(attempts), false);
    }

    public RecognitionReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            Map<String, CandidateResult<FactValue>> facts, List<ProviderAttempt> attempts,
            List<SourceAttempt> sources) {
        this(request, producer, facts, attempts, sources, true);
    }

    private RecognitionReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            Map<String, CandidateResult<FactValue>> facts, List<ProviderAttempt> attempts,
            List<SourceAttempt> sources, boolean validateProjection) {
        this.request = ModelSupport.require(request, "request");
        if (validateProjection && RequestContractValidator.validate(
                request, RequestContractValidator.REPORT_LIMITS) != null) invalid("request");
        this.producer = ModelSupport.require(producer, "producer");
        ModelSupport.require(facts, "facts");
        if (facts.size() != request.facts().size()) invalid("facts");
        LinkedHashMap<String, CandidateResult<FactValue>> ordered = new LinkedHashMap<>();
        for (FactRequirement fact : request.facts()) {
            CandidateResult<FactValue> result = facts.get(fact.key());
            ordered.put(fact.key(), ModelSupport.require(result, "facts"));
        }
        this.facts = Collections.unmodifiableMap(ordered);
        this.attempts = ModelSupport.copyList(attempts, "attempts");
        this.sources = ModelSupport.copyList(sources, "sources");
        ArrayList<ProviderReport> runs = new ArrayList<>();
        int ordinal = 0;
        for (ProviderAttempt attempt : this.attempts) {
            if (attempt.callOrdinal() != ordinal++) invalid("attempts");
            if (attempt instanceof ProviderAttempt.Completed completed) {
                ProviderReport report = completed.report();
                if (!producer.equals(report.producer())) invalid("producer");
                if (validateProjection && !ProviderReportContractValidator.valid(request, report)) invalid("provider");
                runs.add(report);
            }
        }
        this.providers = List.copyOf(runs);
        int sourceIndex = 0;
        for (ProviderAttempt attempt : this.attempts) {
            if (!(attempt instanceof ProviderAttempt.Completed completed)) continue;
            List<SourceReport> actual = completed.report().sources();
            for (int index = 0; index < actual.size(); index++) {
                SourceReport source = actual.get(index);
                if (sourceIndex >= this.sources.size() || !this.sources.get(sourceIndex++).equals(
                        new SourceAttempt(attempt.callOrdinal(), index, source.sourceKind(),
                                source.detectedFormat(), source.state(), source.reasonCode())))
                    invalid("sources");
            }
        }
        if (sourceIndex != this.sources.size()) invalid("sources");
        if (validateProjection && !this.facts.equals(CandidateProjection.project(request, this.attempts)))
            invalid("facts");
    }

    private static Map<String, CandidateResult<FactValue>> projectChecked(
            ExtractionRequestSet request, ExtractorBuildIdentity producer, List<ProviderAttempt> attempts) {
        ModelSupport.require(request, "request");
        if (RequestContractValidator
                .validate(request, RequestContractValidator.REPORT_LIMITS) != null) invalid("request");
        ModelSupport.require(producer, "producer");
        List<ProviderAttempt> checked = ModelSupport.copyList(attempts, "attempts");
        for (ProviderAttempt attempt : checked) {
            if (attempt instanceof ProviderAttempt.Completed completed &&
                    (!producer.equals(completed.report().producer()) ||
                    !ProviderReportContractValidator
                            .valid(request, completed.report()))) invalid("provider");
        }
        return CandidateProjection.project(request, checked);
    }

    private static List<SourceAttempt> sourcesFrom(List<ProviderAttempt> attempts) {
        ArrayList<SourceAttempt> sources = new ArrayList<>();
        for (ProviderAttempt attempt : attempts) {
            if (!(attempt instanceof ProviderAttempt.Completed completed)) continue;
            List<SourceReport> raw = completed.report().sources();
            for (int sourceOrdinal = 0; sourceOrdinal < raw.size(); sourceOrdinal++) {
                SourceReport source = raw.get(sourceOrdinal);
                sources.add(new SourceAttempt(attempt.callOrdinal(), sourceOrdinal,
                        source.sourceKind(), source.detectedFormat(), source.state(), source.reasonCode()));
            }
        }
        return sources;
    }

    private static void invalid(String field) { throw new ModelConstructionException(
            ModelConstructionException.Reason.INVALID_VALUE, field); }
    public ExtractionRequestSet request() { return request; }
    @Override public ExtractorBuildIdentity producer() { return producer; }
    @Override public List<ProviderReport> providers() { return providers; }
    public Map<String, CandidateResult<FactValue>> facts() { return facts; }
    public List<ProviderAttempt> attempts() { return attempts; }
    public List<SourceAttempt> sources() { return sources; }
    public FactLookup<FactValue> fact(String key) {
        CandidateResult<FactValue> found = facts.get(key);
        return found == null ? new FactLookup.NotRequested<>() : found;
    }
}
