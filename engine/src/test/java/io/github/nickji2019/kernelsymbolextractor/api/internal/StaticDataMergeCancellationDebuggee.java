/*
 * Provides a child process that blocks during static data merge so cancellation can be tested
 * deterministically.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;

import java.util.ArrayList;
import java.util.List;

/** Child VM fixture for interrupting the public merge inside StaticData observation validation. */
public final class StaticDataMergeCancellationDebuggee {
    private static final int OBSERVATION_COUNT = 2_048;
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "test:extractor",
                    "0.1.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Prevents construction of the cancellation debuggee utility class. */
    private StaticDataMergeCancellationDebuggee() {}

    /**
     * Runs the static-data merge cancellation debuggee and propagates interruption to the process
     * boundary.
     */
    public static void main(String[] args) throws InterruptedException {
        Fixture fixture = fixture();
        System.out.println("FIXTURE_READY=true");
        Thread worker =
                new Thread(
                        () -> {
                            ExtractionOutcome<CombinedFactReport> outcome =
                                    KernelExtractors.merge(
                                            fixture.request(), List.of(fixture.report()));
                            System.out.println(
                                    "RESULT_CANCELLED="
                                            + (outcome instanceof ExtractionOutcome.Cancelled<?>));
                            System.out.println(
                                    "RESULT_INTERRUPT=" + Thread.currentThread().isInterrupted());
                            System.out.println(
                                    "RESULT_HAS_REPORT="
                                            + (outcome instanceof ExtractionOutcome.Completed<?>));
                            System.out.println("OBSERVATION_COUNT=" + OBSERVATION_COUNT);
                            Thread.interrupted();
                            ExtractionOutcome<CombinedFactReport> retried =
                                    KernelExtractors.merge(
                                            fixture.request(), List.of(fixture.report()));
                            System.out.println(
                                    "RETRY_COMPLETED="
                                            + (retried instanceof ExtractionOutcome.Completed<?>));
                            if (retried
                                    instanceof
                                    ExtractionOutcome.Completed<CombinedFactReport> completed)
                                System.out.println(
                                        "RETRY_FACT_COUNT="
                                                + completed.report().request().queries().size());
                        },
                        "e4a-static-merge-worker");
        worker.start();
        worker.join();
    }

    /** Creates request and provider report inputs for the controlled cancellation scenario. */
    private static Fixture fixture() {
        List<FactQuery<?>> queries = new ArrayList<>(OBSERVATION_COUNT);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < OBSERVATION_COUNT; index++) {
            String symbol = "symbol_" + index;
            String type = "type_" + index;
            queries.add(FactQuery.initializedObject(symbol, type, policy));
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport report =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.STATIC_DATA,
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT,
                        query -> null);
        return new Fixture(request, report);
    }

    /** Groups the analysis request and provider fact report used by the debuggee. */
    private record Fixture(AnalysisRequest request, ProviderFactReport report) {}
}
