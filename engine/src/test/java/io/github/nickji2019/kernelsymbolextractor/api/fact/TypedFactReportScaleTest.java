/*
 * Checks independent addressing of ordered typed queries at multiple collection sizes.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Exercises typed query indexing and equality at multiple collection sizes. */
final class TypedFactReportScaleTest {
    /**
     * Checks that queries remain independently addressable in their supplied order at multiple
     * sizes.
     */
    @Test
    void orderedTypedQueriesRemainIndependentlyAddressableAtMultipleSizes() {
        for (int count : List.of(16, 256)) {
            ProviderAttempt provider =
                    ObjectReferenceFixtures.provider(
                            ProviderKind.BTF, ProviderTerminalState.COMPLETED);
            SourceAttempt source =
                    ObjectReferenceFixtures.source(
                            provider,
                            FactScope.kernelImage(),
                            SourceState.READY,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF);
            List<FactQuery<?>> queries = new ArrayList<>(count);
            List<FactEntry<?>> entries = new ArrayList<>(count);
            List<FactResult<?>> firstResults = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                FactQuery.TypeSize query =
                        FactQuery.typeSize("type" + index, ObjectReferenceFixtures.ONE);
                queries.add(query);
                CandidateEvidence evidence =
                        new CandidateEvidence(
                                FactKind.TYPE_SIZE,
                                ObjectReferenceFixtures.method(
                                        ProviderKind.BTF, FactKind.TYPE_SIZE),
                                source,
                                new EvidenceLocation.ArtifactByteRange(
                                        UInt64.fromBits(index * 8L), UInt64.fromBits(4)),
                                List.of());
                FactValue.OffsetValue value =
                        new FactValue.OffsetValue(
                                UInt64.fromBits(index + 1L), OffsetBase.TYPE_SIZE);
                ValueCandidate<FactValue.OffsetValue> candidate =
                        new ValueCandidate<>(
                                value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
                FactResult<FactValue.OffsetValue> result =
                        new FactResult<>(
                                FactState.VALUE,
                                true,
                                List.of(candidate),
                                List.of(
                                        new FactAttempt.FromSource(
                                                query,
                                                source,
                                                FactAttempt.State.CANDIDATE,
                                                new StableCode("fixture.candidate"))),
                                List.of());
                firstResults.add(result);
                entries.add(new FactEntry<>(query, result));
            }
            AnalysisRequest request = new AnalysisRequest(queries);
            ProviderFactReport report =
                    new ProviderFactReport(
                            request,
                            ObjectReferenceFixtures.PRODUCER,
                            ProviderKind.BTF,
                            entries,
                            List.of(source),
                            provider);
            for (int index = count - 1; index >= 0; index--) {
                FactQuery.TypeSize query = (FactQuery.TypeSize) queries.get(index);
                FactResult<FactValue.OffsetValue> result = report.result(query);
                assertSame(firstResults.get(index), result);
                assertEquals(index + 1L, result.candidates().get(0).value().value().toBits());
                assertSame(source, result.candidates().get(0).evidence().get(0).source());
            }
        }
    }
}
