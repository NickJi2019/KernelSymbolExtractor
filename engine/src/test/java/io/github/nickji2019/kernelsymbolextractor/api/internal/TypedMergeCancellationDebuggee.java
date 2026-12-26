/*
 * Provides a child process that blocks during typed merge so cancellation can be tested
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

/** Provides the typed-merge cancellation debuggee entry point used by subprocess tests. */
public final class TypedMergeCancellationDebuggee {
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "test:extractor",
                    "0.1.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Prevents construction of the typed-merge debuggee utility class. */
    private TypedMergeCancellationDebuggee() {}

    /** Runs the typed-merge cancellation debuggee with the requested workload size. */
    public static void main(String[] args) throws InterruptedException {
        Fixture fixture = fixture(1_025);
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
                        "e4a-merge-worker");
        worker.start();
        worker.join();
    }

    /** Creates request and provider report inputs containing the specified number of facts. */
    private static Fixture fixture(int count) {
        List<FactQuery<?>> queries = new ArrayList<>(count);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < count; index++) {
            String type = "type" + index;
            queries.add(FactQuery.memberOffset(type, List.of("member"), policy));
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport report =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        query -> {
                            int index = request.queries().indexOf(query);
                            return new FactValue.OffsetValue(
                                    UInt64.fromBits(index + 1L), OffsetBase.STRUCT_MEMBER);
                        });
        return new Fixture(request, report);
    }

    /** Groups the analysis request and provider fact report used by the debuggee. */
    private record Fixture(AnalysisRequest request, ProviderFactReport report) {}
}
