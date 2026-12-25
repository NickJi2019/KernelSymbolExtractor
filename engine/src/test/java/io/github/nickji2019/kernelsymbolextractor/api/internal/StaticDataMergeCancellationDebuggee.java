package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.EngineFactReportFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import java.util.ArrayList;
import java.util.List;

/** Child VM fixture for interrupting the public merge inside StaticData observation validation. */
public final class StaticDataMergeCancellationDebuggee {
    private static final int OBSERVATION_COUNT = 2_048;
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);

    private StaticDataMergeCancellationDebuggee() {}

    public static void main(String[] args) throws InterruptedException {
        Fixture fixture = fixture();
        System.out.println("FIXTURE_READY=true");
        Thread worker = new Thread(() -> {
            ExtractionOutcome<CombinedFactReport> outcome =
                    KernelExtractors.merge(fixture.request(), List.of(fixture.report()));
            System.out.println("RESULT_CANCELLED=" + (outcome instanceof ExtractionOutcome.Cancelled<?>));
            System.out.println("RESULT_INTERRUPT=" + Thread.currentThread().isInterrupted());
            System.out.println("RESULT_HAS_REPORT=" + (outcome instanceof ExtractionOutcome.Completed<?>));
            System.out.println("OBSERVATION_COUNT=" + OBSERVATION_COUNT);
            Thread.interrupted();
            ExtractionOutcome<CombinedFactReport> retried =
                    KernelExtractors.merge(fixture.request(), List.of(fixture.report()));
            System.out.println("RETRY_COMPLETED=" + (retried instanceof ExtractionOutcome.Completed<?>));
            if (retried instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)
                System.out.println("RETRY_FACT_COUNT=" + completed.report().request().queries().size());
        }, "e4a-static-merge-worker");
        worker.start();
        worker.join();
    }

    private static Fixture fixture() {
        List<FactQuery<?>> queries = new ArrayList<>(OBSERVATION_COUNT);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < OBSERVATION_COUNT; index++) {
            String symbol = "symbol_" + index;
            String type = "type_" + index;
            queries.add(FactQuery.initializedObject(symbol, type, policy));
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport report = EngineFactReportFixtures.report(request, PRODUCER,
                ProviderKind.STATIC_DATA, SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT,
                query -> null);
        return new Fixture(request, report);
    }

    private record Fixture(AnalysisRequest request, ProviderFactReport report) {}
}
