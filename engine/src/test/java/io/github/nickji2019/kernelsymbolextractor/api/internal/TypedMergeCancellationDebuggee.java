package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.EngineFactReportFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import java.util.ArrayList;
import java.util.List;

public final class TypedMergeCancellationDebuggee {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);

    private TypedMergeCancellationDebuggee() {}

    public static void main(String[] args) throws InterruptedException {
        Fixture fixture = fixture(1_025);
        Thread worker = new Thread(() -> {
            ExtractionOutcome<CombinedFactReport> outcome =
                    KernelExtractors.merge(fixture.request(), List.of(fixture.report()));
            System.out.println("RESULT_CANCELLED=" + (outcome instanceof ExtractionOutcome.Cancelled<?>));
            System.out.println("RESULT_INTERRUPT=" + Thread.currentThread().isInterrupted());
            System.out.println("RESULT_HAS_REPORT=" + (outcome instanceof ExtractionOutcome.Completed<?>));
            Thread.interrupted();
            ExtractionOutcome<CombinedFactReport> retried =
                    KernelExtractors.merge(fixture.request(), List.of(fixture.report()));
            System.out.println("RETRY_COMPLETED=" + (retried instanceof ExtractionOutcome.Completed<?>));
            if (retried instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)
                System.out.println("RETRY_FACT_COUNT=" + completed.report().request().queries().size());
        }, "e4a-merge-worker");
        worker.start();
        worker.join();
    }

    private static Fixture fixture(int count) {
        List<FactQuery<?>> queries = new ArrayList<>(count);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < count; index++) {
            String type = "type" + index;
            queries.add(FactQuery.memberOffset(type, List.of("member"), policy));
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport report = EngineFactReportFixtures.report(request, PRODUCER, ProviderKind.BTF,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, query -> {
                    int index = request.queries().indexOf(query);
                    return new FactValue.OffsetValue(UInt64.fromBits(index + 1L), OffsetBase.STRUCT_MEMBER);
                });
        return new Fixture(request, report);
    }

    private record Fixture(AnalysisRequest request, ProviderFactReport report) {}
}
