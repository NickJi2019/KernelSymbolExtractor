/*
 * Checks fact-report merge validation, evidence retention, precedence, and interruption behavior.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises merge validation and state aggregation for typed provider fact reports. */
final class FactReportMergeContractTest {
    /** Creates a device-tree view fixture for report merge cases. */
    private static DeviceTreeView view() {
        KernelInput input =
                TestSources.inputRawFdt(
                        () -> {
                            throw new AssertionError("merge opened input");
                        });
        return DeviceTreeView.base(DeviceTreeChild.index(input, 0));
    }

    /**
     * Creates a typed fact entry with the requested query, value, source, and satisfaction state.
     */
    private static <T extends FactValue> FactEntry<T> entry(
            FactQuery<T> query, T value, SourceAttempt source, boolean satisfied) {
        var evidence =
                new CandidateEvidence(
                        query.factKind(),
                        EvidenceMethod.forQuery(source.providerAttempt().kind(), query),
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        var candidate =
                new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE, satisfied, evidence);
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
    }

    /** Creates a one-entry provider report for a device-tree property and producer identity. */
    private static ProviderFactReport propertyReport(
            FactQuery.DeviceTreeProperty query, ExtractorBuildIdentity producer, byte value) {
        var attempt =
                new ProviderAttempt(
                        ProviderKind.DEVICE_TREE,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.complete"),
                        producer,
                        List.of());
        var source =
                ObjectReferenceFixtures.source(
                        attempt,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.RAW_FDT,
                        DetectedFormat.FDT);
        var property =
                new FactValue.DeviceTreePropertyValue(
                        query.path(), query.propertyName(), new byte[] {value});
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                producer,
                attempt.kind(),
                List.of(entry(query, property, source, true)),
                List.of(source),
                attempt);
    }

    /**
     * Checks that merge and append retain both property sources and leave conflicts unresolved by
     * report order.
     */
    @Test
    void mergeAndAppendPreserveBothPropertySourcesAndNeverResolveConflictsByOrder() {
        var query = FactQuery.deviceTreeProperty(view(), "/soc", "model");
        var producer = ObjectReferenceFixtures.PRODUCER;
        var first = propertyReport(query, producer, (byte) 1);
        var same = propertyReport(query, producer, (byte) 1);
        var other = propertyReport(query, producer, (byte) 2);
        var request = first.request();
        for (var pair :
                List.of(
                        List.of(first, same),
                        List.of(same, first),
                        List.of(first, other),
                        List.of(other, first))) {
            var left = pair.get(0);
            var right = pair.get(1);
            boolean conflict = pair.contains(other);
            var previous = CombinedFactReport.merge(request, producer, List.of(left));
            var direct = CombinedFactReport.merge(request, producer, pair);
            var result = direct.result(query);
            assertEquals(result, CombinedFactReport.append(previous, right).result(query));
            var outcome = KernelExtractors.merge(request, pair);
            if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
                throw new AssertionError(outcome);
            assertEquals(result, completed.report().result(query));
            assertEquals(conflict ? FactState.CONFLICT : FactState.VALUE, result.state());
            assertEquals(!conflict, result.usable());
            assertEquals(conflict ? 2 : 1, result.candidates().size());
            var evidence =
                    result.candidates().stream().flatMap(c -> c.evidence().stream()).toList();
            assertEquals(2, evidence.size());
            assertSame(left.sources().get(0), evidence.get(0).source());
            assertSame(right.sources().get(0), evidence.get(1).source());
            for (int i = 0; i < result.candidates().size(); i++)
                assertArrayEquals(
                        new byte[] {(byte) (pair.get(i) == other ? 2 : 1)},
                        result.candidates().get(i).value().bytes());
        }
    }

    /** Checks blocking merge rejects invalid reports and observes caller interruption. */
    @Test
    void blockingMergeRejectsInvalidReportsAndHonorsCallerInterruption() {
        var query = FactQuery.deviceTreeProperty(view(), "/soc", "model");
        var report = propertyReport(query, ObjectReferenceFixtures.PRODUCER, (byte) 1);
        var other =
                propertyReport(
                        query,
                        new ExtractorBuildIdentity(
                                DistributionKind.LOCAL,
                                "test:other",
                                "0.1.0",
                                null,
                                SourceTreeState.UNKNOWN),
                        (byte) 1);
        assertEquals(
                "report.duplicate",
                assertInstanceOf(
                                ExtractionOutcome.Rejected.class,
                                KernelExtractors.merge(report.request(), List.of(report, report)))
                        .failure()
                        .detailCode()
                        .value());
        assertEquals(
                "producer.mismatch",
                assertInstanceOf(
                                ExtractionOutcome.Rejected.class,
                                KernelExtractors.merge(report.request(), List.of(report, other)))
                        .failure()
                        .detailCode()
                        .value());
        var unrelated = FactQuery.typeSize("other");
        var projected =
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        KernelExtractors.merge(AnalysisRequest.of(unrelated), List.of(report)));
        var missing = ((CombinedFactReport) projected.report()).result(unrelated);
        assertEquals(FactState.NO_CANDIDATE, missing.state());
        assertFalse(missing.complete());
        assertEquals("merge.no_compatible_evidence", missing.attempts().get(0).reason().value());
        Thread.currentThread().interrupt();
        try {
            assertEquals(
                    new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST),
                    KernelExtractors.merge(report.request(), List.of(report)));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks identical member evidence separately under each requested policy. */
    @Test
    void identicalMemberEvidenceIsEvaluatedUnderEachRequestedPolicy() {
        var one = FactQuery.memberOffset("example", "field", ObjectReferenceFixtures.ONE);
        var two =
                FactQuery.memberOffset(
                        "example", "field", new VerificationPolicy.RequireIndependentFamilies(2));
        var attempt =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        var source =
                ObjectReferenceFixtures.source(
                        attempt,
                        one.scope(),
                        SourceState.READY,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        var value = new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER);
        var report =
                new ProviderFactReport(
                        AnalysisRequest.of(one, two),
                        ObjectReferenceFixtures.PRODUCER,
                        attempt.kind(),
                        List.of(entry(one, value, source, true), entry(two, value, source, false)),
                        List.of(source),
                        attempt);
        var merged = CombinedFactReport.merge(report.request(), report.producer(), List.of(report));
        assertTrue(merged.result(one).usable());
        assertFalse(merged.result(two).usable());
        assertEquals(
                merged.result(one).candidates().get(0).evidence(),
                merged.result(two).candidates().get(0).evidence());
    }

    /** Checks that every typed query kind requires supporting evidence. */
    @Test
    void everyQueryKindRequiresEvidence() {
        var view = view();
        var kinds = EnumSet.noneOf(FactKind.class);
        for (FactQuery<?> query :
                List.of(
                        FactQuery.memberOffset("example", "field"),
                        FactQuery.typeSize("example"),
                        FactQuery.structLayout("example"),
                        FactQuery.enumValue("example", "item"),
                        FactQuery.symbol("item", AddressSpace.TEXT_RELATIVE),
                        FactQuery.symbolNeighbor(
                                UInt64.fromBits(0),
                                AddressSpace.TEXT_RELATIVE,
                                SymbolNeighborDirection.BEFORE),
                        FactQuery.initializedObject("item", "example"),
                        FactQuery.deviceTreeNode(view, "/"),
                        FactQuery.deviceTreeProperty(view, "/soc", "model"),
                        FactQuery.deviceTreeCompatible(view, "/"),
                        FactQuery.deviceTreeMemory(view),
                        FactQuery.deviceTreeReservedMemory(view),
                        FactQuery.physicalRegion(view, "Example"),
                        FactQuery.kernelPhysicalLoad(view),
                        FactQuery.kernelPhysicalOffset(view),
                        FactQuery.codePredicate("event"))) {
            kinds.add(query.factKind());
            assertFalse(
                    ProviderFactReport.policySatisfied(query, List.of()), query.factKind().name());
        }
        assertEquals(EnumSet.allOf(FactKind.class), kinds);
    }

    /**
     * Checks direct merge accepts reports only for matching typed requests and producer identity.
     */
    @Test
    void directMergeAcceptsOnlyMatchingTypedRequestsAndProducerIdentity() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport report =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        CombinedFactReport merged =
                CombinedFactReport.merge(report.request(), report.producer(), List.of(report));
        assertEquals(FactState.VALUE, merged.result(query).state());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        CombinedFactReport.merge(
                                AnalysisRequest.of(
                                        FactQuery.typeSize("other", ObjectReferenceFixtures.ONE)),
                                report.producer(),
                                List.of(report)));
        ExtractorBuildIdentity other =
                new ExtractorBuildIdentity(
                        DistributionKind.LOCAL,
                        "test:other",
                        "0.1.0",
                        null,
                        SourceTreeState.UNKNOWN);
        assertThrows(
                ModelConstructionException.class,
                () -> CombinedFactReport.merge(report.request(), other, List.of(report)));
        assertThrows(
                ModelConstructionException.class,
                () -> CombinedFactReport.merge(null, report.producer(), List.of(report)));
    }

    /** Checks ordinary merge leaves an existing thread interrupt set. */
    @Test
    void ordinaryMergePreservesAnExistingThreadInterrupt() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        Thread.currentThread().interrupt();
        try {
            CombinedFactReport merged =
                    CombinedFactReport.merge(
                            AnalysisRequest.of(query), ObjectReferenceFixtures.PRODUCER, List.of());
            assertEquals(1, merged.request().queries().size());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks removal of the legacy projection bridge method. */
    @Test
    void oldProjectionBridgeIsAbsent() {
        assertThrows(
                ClassNotFoundException.class,
                () ->
                        Class.forName(
                                "io.github.nickji2019.kernelsymbolextractor.api.internal.MergeProjectionBridge"));
    }
}
