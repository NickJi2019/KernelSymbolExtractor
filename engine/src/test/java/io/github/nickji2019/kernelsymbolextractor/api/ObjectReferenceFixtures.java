package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderProbeCatalog;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;
import java.util.Set;

public final class ObjectReferenceFixtures {
    public static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
    public static final VerificationPolicy ONE = new VerificationPolicy.RequireIndependentFamilies(1);
    public static final FactQuery.TypeSize QUERY = FactQuery.typeSize("cred", ONE);
    public static final EvidenceLocation LOCATION = new EvidenceLocation.ArtifactByteRange(
            UInt64.fromBits(8), UInt64.fromBits(4));

    private ObjectReferenceFixtures() {}

    public static ProviderAttempt provider(ProviderKind kind, ProviderTerminalState terminal) {
        return new ProviderAttempt(kind, terminal, new StableCode("fixture." + terminal.name().toLowerCase()),
                PRODUCER, List.of());
    }

    public static SourceAttempt source(ProviderAttempt provider, FactScope scope, SourceState state,
            SourceKind kind, DetectedFormat format) {
        return new SourceAttempt(scope, kind, format, state,
                new StableCode("fixture." + state.name().toLowerCase()),
                state == SourceState.READY ? UInt64.fromBits(64) : null, provider);
    }

    public static EvidenceMethod method(ProviderKind kind, FactKind factKind) {
        EvidenceFamily family = ProviderProbeCatalog.family(kind);
        return new EvidenceMethod(kind, family,
                new StableCode("fixture." + kind.name().toLowerCase() + "." + factKind.name().toLowerCase()),
                Set.of(factKind));
    }

    public static ProviderFactReport valueReport(FactQuery<FactValue.OffsetValue> query, long bits,
            ProviderKind kind, SourceKind sourceKind, DetectedFormat format) {
        ProviderAttempt provider = provider(kind, ProviderTerminalState.COMPLETED);
        SourceAttempt source = source(provider, query.scope(), SourceState.READY, sourceKind, format);
        CandidateEvidence evidence = new CandidateEvidence(query.factKind(), method(kind, query.factKind()),
                source, LOCATION, List.of());
        FactValue.OffsetValue value = new FactValue.OffsetValue(UInt64.fromBits(bits), OffsetBase.TYPE_SIZE);
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(value,
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactEntry<FactValue.OffsetValue> entry = new FactEntry<>(query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
        return new ProviderFactReport(AnalysisRequest.of(query), PRODUCER, kind, List.of(entry),
                List.of(source), provider);
    }

    public static ProviderFactReport emptyReport(FactQuery<?> query, ProviderKind kind, FactState factState,
            ProviderTerminalState terminal) {
        ProviderAttempt provider = provider(kind, terminal);
        FactAttempt attempt = new FactAttempt.FromProvider(query, provider,
                factState == FactState.FAILED ? FactAttempt.State.FAILED : FactAttempt.State.MISS,
                new StableCode("fixture.fact." + factState.name().toLowerCase()));
        FactResult<FactValue> result = new FactResult<>(factState, false, List.of(),
                List.of(attempt), List.of());
        @SuppressWarnings("unchecked") FactQuery<FactValue> typed = (FactQuery<FactValue>) query;
        return new ProviderFactReport(AnalysisRequest.of(query), PRODUCER, kind,
                List.of(new FactEntry<>(typed, result)), List.of(), provider);
    }
}
