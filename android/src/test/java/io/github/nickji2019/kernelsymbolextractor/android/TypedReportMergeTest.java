package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TypedReportMergeTest {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);

    @Test public void coreMergeReturnsOnlyTypedCombinedFactReport() {
        FactQuery.TypeSize query = FactQuery.typeSize("task_struct");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderAttempt attempt = attempt();
        ProviderFactReport provider = provider(request, query, attempt);

        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.merge(request, List.of(provider));

        assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertSame(attempt, report.attempts().get(0));
        assertSame(attempt, report.result(query).attempts().get(0) instanceof FactAttempt.FromProvider from
                ? from.provider() : null);
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
    }

    @Test public void duplicateProviderReportIsRejected() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "pid");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderFactReport provider = provider(request, query, attempt());
        assertTrue(KernelExtractors.merge(request, List.of(provider, provider))
                instanceof ExtractionOutcome.Rejected<?>);
    }

    @Test public void callerInterruptionCancelsCoreMergeAndRemainsSet() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "pid");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderFactReport report = provider(request, query, attempt());
        List<ProviderFactReport> interrupted = new java.util.AbstractList<>() {
            @Override public ProviderFactReport get(int index) {
                Thread.currentThread().interrupt();
                return report;
            }
            @Override public int size() { return 1; }
        };
        try {
            assertTrue(KernelExtractors.merge(request, interrupted) instanceof ExtractionOutcome.Cancelled<?>);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private static ProviderAttempt attempt() {
        return new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.NOT_APPLICABLE,
                new StableCode("provider.no_candidate"), PRODUCER, List.of());
    }

    private static ProviderFactReport provider(AnalysisRequest request, FactQuery<?> rawQuery,
            ProviderAttempt attempt) {
        return providerTyped(request, cast(rawQuery), attempt);
    }

    private static <T extends FactValue> ProviderFactReport providerTyped(AnalysisRequest request,
            FactQuery<T> query, ProviderAttempt attempt) {
        FactAttempt factAttempt = new FactAttempt.FromProvider(query, attempt, FactAttempt.State.MISS,
                new StableCode("fact.no_candidate"));
        FactResult<T> result = new FactResult<>(FactState.NO_CANDIDATE, true, List.of(),
                List.of(factAttempt), List.of());
        return new ProviderFactReport(request, PRODUCER, ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)), List.of(), attempt);
    }

    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> cast(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }
}
