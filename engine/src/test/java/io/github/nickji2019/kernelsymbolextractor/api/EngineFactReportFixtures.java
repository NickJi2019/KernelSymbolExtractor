/*
 * Builds reusable provider fact reports for engine API tests.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Direct object-graph fixtures for engine tests; no legacy report projection is involved. */
public final class EngineFactReportFixtures {
    private static final EvidenceLocation LOCATION =
            new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(16), UInt64.fromBits(4));

    /** Prevents construction of this report fixture utility. */
    private EngineFactReportFixtures() {}

    /** Builds a report using a value function and default source size behavior. */
    public static ProviderFactReport report(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            Function<FactQuery<?>, FactValue> valueFor) {
        return report(
                request,
                producer,
                kind,
                sourceKind,
                format,
                UInt64.fromBits(64),
                query ->
                        query.factKind() == FactKind.STRUCT_LAYOUT
                                || query.factKind() == FactKind.SYMBOL_LOOKUP
                                || query.factKind() == FactKind.INITIALIZED_OBJECT,
                valueFor);
    }

    /** Builds a report with explicit source byte count and value mapping. */
    public static ProviderFactReport report(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            UInt64 sourceByteCount,
            Function<FactQuery<?>, FactValue> valueFor) {
        return report(
                request,
                producer,
                kind,
                sourceKind,
                format,
                sourceByteCount,
                query ->
                        query.factKind() == FactKind.STRUCT_LAYOUT
                                || query.factKind() == FactKind.SYMBOL_LOOKUP
                                || query.factKind() == FactKind.INITIALIZED_OBJECT,
                valueFor);
    }

    /** Builds a report with explicit source size and query applicability predicate. */
    public static ProviderFactReport report(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            UInt64 sourceByteCount,
            Predicate<FactQuery<?>> supports,
            Function<FactQuery<?>, FactValue> valueFor) {
        ProviderAttempt provider =
                new ProviderAttempt(
                        kind,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        FactScope scope =
                request.queries().isEmpty()
                        ? FactScope.kernelImage()
                        : request.queries().get(0).scope();
        SourceAttempt source =
                new SourceAttempt(
                        scope,
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        sourceByteCount,
                        provider);
        List<FactEntry<?>> entries = new ArrayList<>(request.queries().size());
        for (FactQuery<?> query : request.queries()) {
            FactValue value = valueFor.apply(query);
            entries.add(
                    value == null
                            ? (supports.test(query)
                                    ? unavailable(query, source)
                                    : unsupported(query))
                            : candidate(query, value, source));
        }
        return new ProviderFactReport(request, producer, kind, entries, List.of(source), provider);
    }

    /** Builds an unavailable fact entry with its source attempt. */
    private static <T extends FactValue> FactEntry<T> unavailable(
            FactQuery<T> query, SourceAttempt source) {
        FactAttempt attempt =
                new FactAttempt.FromSource(
                        query,
                        source,
                        FactAttempt.State.UNAVAILABLE,
                        new StableCode("fixture.fact_unavailable"));
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.NO_CANDIDATE, false, List.of(), List.of(attempt), List.of()));
    }

    /** Builds an unsupported fact entry for the query. */
    private static <T extends FactValue> FactEntry<T> unsupported(FactQuery<T> query) {
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
    }

    /** Builds a candidate fact entry with the supplied value and source. */
    private static <T extends FactValue> FactEntry<T> candidate(
            FactQuery<T> query, FactValue value, SourceAttempt source) {
        if (!query.valueClass().isInstance(value))
            throw new IllegalArgumentException("query/value mismatch");
        T typedValue = query.valueClass().cast(value);
        EvidenceMethod method = EvidenceMethod.forQuery(source.providerAttempt().kind(), query);
        CandidateEvidence evidence =
                new CandidateEvidence(query.factKind(), method, source, LOCATION, List.of());
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        typedValue, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
    }
}
