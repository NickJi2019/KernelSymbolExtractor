/*
 * Checks typed report merge behavior and cancellation propagation.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/** Exercises merging provider reports into the typed combined report. */
public final class TypedReportMergeTest {
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "test:extractor",
                    "0.1.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Builds the provider-attempt metadata shared by typed merge tests. */
    private static ProviderAttempt attempt() {
        return new ProviderAttempt(
                ProviderKind.BTF,
                ProviderTerminalState.NOT_APPLICABLE,
                new StableCode("provider.no_candidate"),
                PRODUCER,
                List.of());
    }

    /** Builds a provider report containing the supplied raw query and attempt. */
    private static ProviderFactReport provider(
            AnalysisRequest request, FactQuery<?> rawQuery, ProviderAttempt attempt) {
        return providerTyped(request, cast(rawQuery), attempt);
    }

    /** Builds a typed provider report for the supplied query and attempt. */
    private static <T extends FactValue> ProviderFactReport providerTyped(
            AnalysisRequest request, FactQuery<T> query, ProviderAttempt attempt) {
        FactAttempt factAttempt =
                new FactAttempt.FromProvider(
                        query,
                        attempt,
                        FactAttempt.State.MISS,
                        new StableCode("fact.no_candidate"));
        FactResult<T> result =
                new FactResult<>(
                        FactState.NO_CANDIDATE, true, List.of(), List.of(factAttempt), List.of());
        return new ProviderFactReport(
                request,
                PRODUCER,
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                List.of(),
                attempt);
    }

    /** Casts an untyped query for test fixture construction. */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> cast(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    /** Checks that core merging returns only a typed combined fact report. */
    @Test
    public void coreMergeReturnsOnlyTypedCombinedFactReport() {
        FactQuery.TypeSize query = FactQuery.typeSize("task_struct");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderAttempt attempt = attempt();
        ProviderFactReport provider = provider(request, query, attempt);

        ExtractionOutcome<CombinedFactReport> outcome =
                KernelExtractors.merge(request, List.of(provider));

        assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertSame(attempt, report.attempts().get(0));
        assertSame(
                attempt,
                report.result(query).attempts().get(0) instanceof FactAttempt.FromProvider from
                        ? from.provider()
                        : null);
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
    }

    /** Checks that submitting the same provider report twice is rejected. */
    @Test
    public void duplicateProviderReportIsRejected() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "pid");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderFactReport provider = provider(request, query, attempt());
        assertTrue(
                KernelExtractors.merge(request, List.of(provider, provider))
                        instanceof ExtractionOutcome.Rejected<?>);
    }

    /** Checks that caller interruption cancels merging and remains set on return. */
    @Test
    public void callerInterruptionCancelsCoreMergeAndRemainsSet() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "pid");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderFactReport report = provider(request, query, attempt());
        List<ProviderFactReport> interrupted =
                new java.util.AbstractList<>() {
                    /** Returns the indexed provider report from the test collection. */
                    @Override
                    public ProviderFactReport get(int index) {
                        Thread.currentThread().interrupt();
                        return report;
                    }

                    /** Returns the number of provider reports in the collection. */
                    @Override
                    public int size() {
                        return 1;
                    }
                };
        try {
            assertTrue(
                    KernelExtractors.merge(request, interrupted)
                            instanceof ExtractionOutcome.Cancelled<?>);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
