package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class CandidateProjectionScaleTest {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);

    @Test void fullTraversalAtTwoSizesBuildsOneIndexAndKeepsStableEntries() throws Exception {
        for (int count : List.of(16, 256)) {
            List<FactRequirement> facts = new ArrayList<>();
            List<ProviderObservation> observations = new ArrayList<>();
            for (int ordinal = 0; ordinal < count; ordinal++) {
                String key = "f" + ordinal;
                ProbeSpec.BtfTypeSize probe = new ProbeSpec.BtfTypeSize("type" + ordinal);
                facts.add(new FactRequirement(key, new FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                        true, List.of(probe), List.of(),
                        new VerificationPolicy.RequireIndependentFamilies(1)));
                observations.add(new ProviderObservation.Candidate(key, probe,
                        new FactValue.OffsetValue(UInt64.fromBits(ordinal + 1), OffsetBase.TYPE_SIZE),
                        new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                        List.of()));
            }
            ExtractionRequestSet request = new ExtractionRequestSet(facts);
            SourceReport source = new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                    SourceState.READY, UInt64.fromBits(1024), new StableCode("source.ready"),
                    List.of(), observations);
            BtfReport report = new BtfReport(request, PRODUCER,
                    new ProviderReport(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                            new StableCode("provider.ready"), PRODUCER, List.of(), List.of(source)));
            Field holder = BtfReport.class.getDeclaredField("candidates");
            holder.setAccessible(true);
            Object cache = holder.get(report);
            Field index = cache.getClass().getDeclaredField("facts");
            index.setAccessible(true);
            assertNull(index.get(cache));
            Object[] first = new Object[count];
            for (int ordinal = 0; ordinal < count; ordinal++) {
                first[ordinal] = report.fact("f" + ordinal);
                assertEquals(FactState.VALUE, ((CandidateResult<?>) first[ordinal]).state());
            }
            Object built = index.get(cache);
            assertInstanceOf(Map.class, built);
            assertEquals(count, ((Map<?, ?>) built).size());
            for (int ordinal = count - 1; ordinal >= 0; ordinal--)
                assertSame(first[ordinal], report.fact("f" + ordinal));
            assertSame(built, index.get(cache));
        }
    }
}
