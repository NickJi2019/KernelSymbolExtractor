package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.EngineFactReportFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DependencyLink;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.InitializedValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.MemberResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ViewProvenance;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PreparedAnalyzerContractTest {
    private static ArtifactSource bytes(byte[] content, AtomicInteger reads, List<String> events) {
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return content.length; }
            @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                if (offset < 0 || length < 1 || offset > content.length || length > content.length - offset)
                    throw new java.io.IOException("range");
                reads.incrementAndGet();
                events.add("read");
                return ByteChunk.copyOf(ByteBuffer.wrap(content, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
    }

    static ArtifactSource countedBytes(byte[] content, AtomicInteger opens, AtomicInteger closes) {
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return content.length; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (offset < 0 || length < 1 || offset > content.length || length > content.length - offset)
                        throw new java.io.IOException("range");
                    return ByteChunk.copyOf(ByteBuffer.wrap(content, (int) offset, length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
    }

    private static ArtifactSource taggedImageBytes(byte[] content, String tag,
            List<String> objectReads) {
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return content.length; }
            @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                if (offset < 0 || length < 1 || offset > content.length || length > content.length - offset)
                    throw new java.io.IOException("range");
                if (offset == 2560) objectReads.add(tag);
                return ByteChunk.copyOf(ByteBuffer.wrap(content, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
    }

    private static byte[] tinyImageWithFooObject() {
        byte[] imageBytes = tinyImageWithKallsyms();
        System.arraycopy(tinyFooBtf(), 0, imageBytes, 2048, tinyFooBtf().length);
        ByteBuffer.wrap(imageBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(2560, 0x12345678);
        return imageBytes;
    }

    private static byte[] systemMap() {
        return "ffffffc000000000 T _text\nffffffc000000100 T _stext\n"
                .getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] tinyBtf() {
        return tinyBtf(16);
    }

    private static byte[] tinyBtf(int memberBitOffset) {
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer output = ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        output.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        output.putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        output.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        output.putInt(5).putInt((4 << 24) | 1).putInt(memberBitOffset);
        output.putInt(9).putInt(1).putInt(32);
        output.put(strings);
        ByteBuffer.wrap(output.array()).order(ByteOrder.LITTLE_ENDIAN).putInt(24 + 16 + 12 + 8,
                memberBitOffset);
        return output.array();
    }

    static byte[] tinyFooBtf() {
        ByteBuffer types = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        types.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        types.putInt(5).putInt((4 << 24) | 1).putInt(16);
        types.putInt(9).putInt(1).putInt(0);
        types.putInt(13).putInt((6 << 24) | 1).putInt(4);
        types.putInt(19).putInt(7);
        byte[] typeBytes = java.util.Arrays.copyOf(types.array(), types.position());
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0,
                'b', 'a', 'r', 0, 'e', 'n', 'u', 'm', 'x', 0, 'v', 'a', 'l', 'u', 'e', 0};
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        header.putInt(24).putInt(0).putInt(typeBytes.length).putInt(typeBytes.length).putInt(strings.length);
        return ByteBuffer.allocate(header.capacity() + typeBytes.length + strings.length)
                .put(header.array()).put(typeBytes).put(strings).array();
    }

    private static byte[] arm64ImageWithTrailingBtf() {
        return arm64ImageWithBtf(0L, tinyBtf());
    }

    private static byte[] arm64ImageWithBtf(long declaredImageSize, byte[]... tables) {
        int payloadSize = 0;
        for (byte[] table : tables) payloadSize += table.length;
        byte[] image = new byte[64 + payloadSize];
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, declaredImageSize);
        image[56] = 'A'; image[57] = 'R'; image[58] = 'M'; image[59] = 'd';
        int offset = 64;
        for (byte[] table : tables) {
            System.arraycopy(table, 0, image, offset, table.length);
            offset += table.length;
        }
        return image;
    }

    @Test void closedTableReportsDistinguishAMissFromAnUnrequestedQuery() throws Exception {
        var opens = new AtomicInteger();
        var closes = new AtomicInteger();
        var source = KernelSource.rawBtf(countedBytes(tinyFooBtf(), opens, closes),
                BtfTarget.AARCH64_LE);
        for (FactReport report : reportsAfterClose(source, closes)) {
            assertLookupBoundary(report);
            var found = report.result(FactQuery.typeSize("int"));
            assertTrue(found.usable());
            assertEquals(4L, found.candidates().get(0).value().value().toBits());
            var missing = report.result(FactQuery.typeSize("absent"));
            assertNoCandidate(missing, true, FactAttempt.State.MISS, "btf.not_found");
        }
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    @Test void closedImageReportsKeepMissingMetadataDistinctFromAnUnrequestedQuery() throws Exception {
        var opens = new AtomicInteger();
        var closes = new AtomicInteger();
        var source = KernelSource.arm64Image(countedBytes(arm64ImageWithBtf(64), opens, closes));
        for (FactReport report : reportsAfterClose(source, closes)) {
            assertLookupBoundary(report);
            for (String name : List.of("int", "absent")) {
                assertNoCandidate(report.result(FactQuery.typeSize(name)), false,
                        FactAttempt.State.UNAVAILABLE, "btf.no_table");
            }
        }
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    private static List<FactReport> reportsAfterClose(KernelSource source, AtomicInteger closes) throws Exception {
        var request = AnalysisRequest.of(FactQuery.typeSize("int"), FactQuery.typeSize("absent"));
        ProviderFactReport direct;
        CombinedFactReport analyzed;
        try (var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(source)).resources()) {
            assertEquals(1, owner.resources().size());
            direct = completedLookup(KernelExtractors.btf().extract(request, owner.resources().get(0)));
            analyzed = completedLookup(KernelExtractors.analyzer().analyzePrepared(request, owner.resources()));
        }
        assertEquals(1, closes.get());
        var merged = completedLookup(KernelExtractors.merge(request, List.of(direct)));
        return List.of(direct, analyzed, merged);
    }

    private static <T> T completedLookup(ExtractionOutcome<T> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<T> done) return done.report();
        return fail(outcomeDetail(outcome));
    }

    private static void assertLookupBoundary(FactReport report) {
        for (var outside : List.of(
                FactQuery.typeSize("int", new VerificationPolicy.RequireIndependentFamilies(2)),
                FactQuery.typeSize(FactScope.kernelModule("demo"), "int"))) {
            var failure = assertThrows(ModelConstructionException.class, () -> report.result(outside));
            assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
            assertEquals("query", failure.fieldName());
        }
        var failure = assertThrows(ModelConstructionException.class, () -> report.result(null));
        assertEquals(ModelConstructionException.Reason.NULL_FIELD, failure.reason());
        assertEquals("query", failure.fieldName());
    }

    private static void assertNoCandidate(FactResult<?> result, boolean complete,
            FactAttempt.State attempt, String reason) {
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(complete, result.complete());
        assertFalse(result.usable());
        assertTrue(result.candidates().isEmpty());
        assertEquals(1, result.attempts().size());
        assertEquals(attempt, result.attempts().get(0).state());
        assertEquals(reason, result.attempts().get(0).reason().value());
    }

    @Test void noInputsReturnCallerQueryNoInputAndInvalidErasedItemsAreRejected() {
        FactQuery.TypeSize query = FactQuery.typeSize("type_name",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var outcome = KernelExtractors.analyzer().analyzePrepared(request, List.of());
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) assertInstanceOf(
                ExtractionOutcome.Completed.class, outcome)).report();
        assertSame(query, report.request().queries().get(0));
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
        assertEquals("analysis.no_input", report.result(query).attempts().get(0).reason().value());

        @SuppressWarnings({"rawtypes", "unchecked"}) List<KernelResource> invalid = (List) List.of("wrong");
        assertEquals("request.invalid", assertInstanceOf(ExtractionOutcome.Rejected.class,
                KernelExtractors.analyzer().analyzePrepared(request, invalid)).failure().detailCode().value());
    }

    @Test void testAdapterDeduplicatesOnlyIdenticalInputSelections() {
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("unused",
                new VerificationPolicy.RequireIndependentFamilies(1)));

        AtomicInteger sameFamilyOpens = new AtomicInteger();
        AtomicInteger sameFamilyCloses = new AtomicInteger();
        ArtifactSource sameFamilySource = countedBytes(systemMap(), sameFamilyOpens, sameFamilyCloses);
        var sameFamilyOutcome = PreparedAnalyzerTestSupport.analyze(request, List.of(
                KernelInput.systemMap(sameFamilySource), KernelInput.systemMap(sameFamilySource)));
        assertInstanceOf(ExtractionOutcome.Completed.class, sameFamilyOutcome,
                outcomeDetail(sameFamilyOutcome));
        assertEquals(1, sameFamilyOpens.get());
        assertEquals(1, sameFamilyCloses.get());

        AtomicInteger familyOpens = new AtomicInteger();
        AtomicInteger familyCloses = new AtomicInteger();
        ArtifactSource sharedFamilySource = countedBytes(systemMap(), familyOpens, familyCloses);
        var familyOutcome = PreparedAnalyzerTestSupport.analyze(request, List.of(
                KernelInput.systemMap(sharedFamilySource), KernelInput.procKallsyms(sharedFamilySource)));
        assertInstanceOf(ExtractionOutcome.Completed.class, familyOutcome, outcomeDetail(familyOutcome));
        assertEquals(2, familyOpens.get(), "different source families need independent preparation owners");
        assertEquals(2, familyCloses.get());

        AtomicInteger declarationOpens = new AtomicInteger();
        AtomicInteger declarationCloses = new AtomicInteger();
        ArtifactSource sharedDeclarationSource = countedBytes(systemMap(), declarationOpens, declarationCloses);
        var declarationOutcome = PreparedAnalyzerTestSupport.analyze(request, List.of(
                KernelInput.kallsymsText(sharedDeclarationSource, AddressSpace.STATIC_VIRTUAL),
                KernelInput.kallsymsText(sharedDeclarationSource, AddressSpace.RUNTIME_VIRTUAL)));
        assertInstanceOf(ExtractionOutcome.Completed.class, declarationOutcome,
                outcomeDetail(declarationOutcome));
        assertEquals(2, declarationOpens.get(), "different declared coordinates need independent owners");
        assertEquals(2, declarationCloses.get());
    }

    @Test void preparedImageStaticDataRequiresAnExplicitMappingAndRunsAfterEarlyProviders() throws Exception {
        byte[] imageBytes = arm64ImageWithBtf(0L);
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(imageBytes, reads, new ArrayList<>());
        FactQuery.InitializedObject object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(object);
        PreparationOutcome.Ready ready = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(source)));
        PreparedResources unselectedOwner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(source))).resources();
        try (PreparedResources owner = ready.resources(); PreparedResources ignored = unselectedOwner) {
            Arm64Image image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            Arm64Image unselectedImage = ignored.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            var noMappingOutcome = KernelExtractors.analyzer().analyzePrepared(request, List.of(image));
            CombinedFactReport withoutMapping = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    assertInstanceOf(ExtractionOutcome.Completed.class, noMappingOutcome,
                            outcomeDetail(noMappingOutcome))).report();
            assertFalse(withoutMapping.attempts().stream()
                    .anyMatch(attempt -> attempt.kind() == ProviderKind.STATIC_DATA));

            var unselectedMappingOutcome = KernelExtractors.analyzer().analyzePrepared(request, List.of(image),
                    Map.of(unselectedImage, UInt64.fromBits(0)), List.of());
            CombinedFactReport unselectedMapping = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    assertInstanceOf(ExtractionOutcome.Completed.class, unselectedMappingOutcome,
                            outcomeDetail(unselectedMappingOutcome))).report();
            assertFalse(unselectedMapping.attempts().stream()
                    .anyMatch(attempt -> attempt.kind() == ProviderKind.STATIC_DATA));

            var mappedOutcome = KernelExtractors.analyzer().analyzePrepared(request, List.of(image),
                    Map.of(image, UInt64.fromBits(0)), List.of());
            CombinedFactReport mapped = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    assertInstanceOf(ExtractionOutcome.Completed.class, mappedOutcome,
                            outcomeDetail(mappedOutcome))).report();
            assertEquals(List.of(object), mapped.request().queries());
            assertTrue(mapped.attempts().stream().anyMatch(attempt ->
                    attempt.kind() == ProviderKind.STATIC_DATA
                            && attempt.reason().value().equals("static.not_opened")));
        }
    }

    @Test void preparedImageMappingValidationPrecedesExternalProviders() {
        FactQuery.TypeSize query = FactQuery.typeSize("type_name",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger calls = new AtomicInteger();
        KernelEvidenceProvider<String> external = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) { return true; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                calls.incrementAndGet();
                throw new AssertionError("invalid image mapping must fail before provider execution");
            }
        };
        Map raw = new java.util.HashMap();
        raw.put("not-an-image", UInt64.fromBits(0));
        var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(), raw,
                List.of(new ProviderCall<>(external, "external")));
        assertEquals("request.invalid", assertInstanceOf(ExtractionOutcome.Rejected.class, outcome)
                .failure().detailCode().value());
        assertEquals(0, calls.get());

        raw.clear();
        raw.put(null, UInt64.fromBits(0));
        var nullKey = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(), raw,
                List.of(new ProviderCall<>(external, "external")));
        assertEquals("request.invalid", assertInstanceOf(ExtractionOutcome.Rejected.class, nullKey)
                .failure().detailCode().value());
        raw.clear();
        raw.put("not-an-image", "not-an-offset");
        var invalidOffset = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(), raw,
                List.of(new ProviderCall<>(external, "external")));
        assertEquals("request.invalid", assertInstanceOf(ExtractionOutcome.Rejected.class, invalidOffset)
                .failure().detailCode().value());
        assertEquals(0, calls.get());
    }

    @Test void preparedImageStaticDataConsumesThePhaseOneDependencySnapshot() throws Exception {
        byte[] imageBytes = tinyImageWithFooObject();
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(imageBytes, reads, new ArrayList<>());
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.InitializedObject object = FactQuery.initializedObject("foo_obj", "foo", policy);
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), "foo", policy);
        FactQuery.SymbolLookup symbol = FactQuery.symbol(object.scope(), "foo_obj",
                AddressSpace.TEXT_RELATIVE, policy);

        PreparationOutcome.Ready prepared = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image preparedImage = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            AnalysisRequest request = AnalysisRequest.of(object);
            var outcome = KernelExtractors.analyzer().analyzePrepared(request, List.of(preparedImage),
                    Map.of(preparedImage, UInt64.fromBits(512)), List.of());
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    assertInstanceOf(ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
            FactResult<?> result = report.result(object);
            assertTrue(result.usable(), () -> "state=" + result.state() + " attempts=" + result.attempts()
                    + " providers=" + report.attempts().stream().map(attempt -> attempt.kind() + "/"
                            + attempt.reason().value()).toList() + " supports=" + result.supportingFacts().stream()
                            .map(fact -> fact.query() + "/" + fact.result().state() + "/"
                                    + fact.result().candidates().size()).toList());
            assertTrue(result.candidates().stream().anyMatch(candidate -> {
                FactValue.InitializedObjectValue value = (FactValue.InitializedObjectValue) candidate.value();
                MemberResult.Value member = (MemberResult.Value) value.value().members().get(0).read();
                return ((InitializedValue.IntegerValue) member.value()).bits().toBits() == 0x12345678L;
            }));
            assertTrue(result.candidates().stream().flatMap(candidate -> candidate.evidence().stream())
                    .anyMatch(evidence -> evidence.providerKind() == ProviderKind.STATIC_DATA
                            && evidence.sourceKind() == SourceKind.ARM64_IMAGE));
            assertTrue(result.supportingFacts().stream().anyMatch(fact -> fact.query().equals(layout)));
            assertTrue(result.supportingFacts().stream().anyMatch(fact -> fact.query().equals(symbol)));
            for (SupportingFact<?> support : result.supportingFacts()) {
                FactResult<?> dependencyResult = support.result();
                assertEquals(1, dependencyResult.candidates().size());
                ValueCandidate<?> finalCandidate = dependencyResult.candidates().get(0);
                List<SupportObservation> linked = result.candidates().get(0).evidence().stream()
                        .filter(evidence -> evidence.providerKind() == ProviderKind.STATIC_DATA)
                        .flatMap(evidence -> evidence.supports().stream())
                        .filter(candidateSupport -> candidateSupport.query().equals(support.query())).toList();
                assertFalse(linked.isEmpty());
                for (SupportObservation supportObservation : linked) {
                    DependencyLink dependencyLink = supportObservation.dependencyLink().orElseThrow();
                    assertSame(support.query(), dependencyLink.query(), "the final graph retains the planned query identity");
                    ValueCandidate<?> snapshotCandidate = dependencyLink.candidate();
                    assertNotSame(finalCandidate, snapshotCandidate,
                            "final regrouping may rebuild a candidate while the link retains its phase-one snapshot");
                    assertEquals(finalCandidate.value(), snapshotCandidate.value());
                    assertEquals(finalCandidate.evidenceLevel(), snapshotCandidate.evidenceLevel());
                    assertEquals(finalCandidate.policySatisfied(), snapshotCandidate.policySatisfied());
                    assertEquals(finalCandidate.evidence().size(), snapshotCandidate.evidence().size());
                    for (int index = 0; index < finalCandidate.evidence().size(); index++) {
                        CandidateEvidence finalEvidence = (CandidateEvidence) finalCandidate.evidence().get(index);
                        CandidateEvidence snapshotEvidence = (CandidateEvidence) snapshotCandidate.evidence().get(index);
                        assertSame(finalEvidence.source(), snapshotEvidence.source());
                        assertEquals(finalEvidence.providerKind(), snapshotEvidence.providerKind());
                        assertEquals(finalEvidence.location(), snapshotEvidence.location());
                    }
                }
            }
        }
    }

    @Test void repeatedMappedImageOccurrencesShareOneDependencySnapshotAndKeepOrder() throws Exception {
        List<String> objectReads = new ArrayList<>();
        PreparedResources firstOwner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(taggedImageBytes(
                        tinyImageWithFooObject(), "first", objectReads)))).resources();
        PreparedResources secondOwner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(taggedImageBytes(
                        tinyImageWithFooObject(), "second", objectReads)))).resources();
        try (firstOwner; secondOwner) {
            Arm64Image first = firstOwner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            Arm64Image second = secondOwner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            FactQuery.InitializedObject object = FactQuery.initializedObject("foo_obj", "foo",
                    new VerificationPolicy.RequireIndependentFamilies(1));
            var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(object),
                    List.of(first, second, first), Map.of(first, UInt64.fromBits(512),
                            second, UInt64.fromBits(512)), List.of());
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
            assertEquals(List.of("first", "second", "first"), objectReads);
            FactResult<?> result = report.result(object);
            assertTrue(result.usable());
            assertEquals(1, result.candidates().size());
            List<FactEvidence> staticEvidence = result.candidates().get(0).evidence().stream()
                    .filter(evidence -> evidence.providerKind() == ProviderKind.STATIC_DATA).toList();
            assertEquals(3, staticEvidence.size());
            assertEquals(3, report.attempts().stream()
                    .filter(attempt -> attempt.kind() == ProviderKind.STATIC_DATA).count());

            Map<FactKind, ValueCandidate<?>> snapshotByKind = new java.util.EnumMap<>(FactKind.class);
            for (FactEvidence evidence : staticEvidence) {
                for (SupportObservation support : evidence.supports()) {
                    ValueCandidate<?> prior = snapshotByKind.putIfAbsent(support.query().factKind(),
                            support.dependencyLink().orElseThrow().candidate());
                    if (prior != null)
                        assertSame(prior, support.dependencyLink().orElseThrow().candidate(),
                                "all mapped occurrences must consume the same phase-one dependency snapshot");
                }
            }
            assertEquals(2, snapshotByKind.size());
        }
    }

    @Test void externalStaticDataAttemptStopsBuiltInPhaseWithoutDroppingPhaseOneEvidence() throws Exception {
        byte[] imageBytes = tinyImageWithFooObject();
        ArtifactSource source = bytes(imageBytes, new AtomicInteger(), new ArrayList<>());
        PreparedResources prepared = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(source))).resources();
        try (prepared) {
            Arm64Image image = prepared.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            FactQuery.InitializedObject object = FactQuery.initializedObject("foo_obj", "foo",
                    new VerificationPolicy.RequireIndependentFamilies(1));
            KernelEvidenceProvider<String> externalStaticData = new KernelEvidenceProvider<>() {
                @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
                @Override public boolean supports(FactQuery<?> query, String input) {
                    return query.equals(object);
                }
                @Override public ExtractionOutcome<ProviderFactReport> extract(
                        AnalysisRequest request, String input) {
                    return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                            new ExtractionFailure(new StableCode("source.unavailable"),
                                    new StableCode("source.external_static_data")));
                }
            };
            var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(object),
                    List.of(image), Map.of(image, UInt64.fromBits(512)),
                    List.of(new ProviderCall<>(externalStaticData, "external")));
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
            List<ProviderAttempt> staticAttempts = report.attempts().stream()
                    .filter(attempt -> attempt.kind() == ProviderKind.STATIC_DATA).toList();
            assertEquals(2, staticAttempts.size());
            assertTrue(staticAttempts.stream().anyMatch(attempt -> attempt.reason().value()
                    .equals("source.external_static_data")));
            assertTrue(staticAttempts.stream().anyMatch(attempt -> attempt.reason().value()
                    .equals("static.dependency_invalid")));
            assertEquals(FactState.FAILED, report.result(object).state());
            assertEquals(List.of(FactKind.STRUCT_LAYOUT, FactKind.SYMBOL_LOOKUP),
                    report.result(object).supportingFacts().stream()
                            .map(support -> support.query().factKind()).toList());
            assertTrue(report.result(object).supportingFacts().stream().allMatch(support ->
                    !support.result().candidates().isEmpty()
                            && support.result().candidates().stream().flatMap(candidate -> candidate.evidence().stream())
                                    .anyMatch(evidence -> evidence.providerKind() == ProviderKind.BTF
                                            || evidence.providerKind() == ProviderKind.SYMBOL)));
        }
    }

    private static byte[] tinyImageWithKallsyms() {
        byte[] bytes = new byte[4096];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(16, bytes.length);
        bytes[56] = 'A'; bytes[57] = 'R'; bytes[58] = 'M'; bytes[59] = 'd';
        List<String> names = List.of("T_text", "Dfoo_obj", "T_end");
        long[] addresses = {0x1000, 0x1800, 0x2000};
        buffer.putInt(64, names.size());
        int cursor = 72;
        for (String name : names) {
            byte[] encoded = name.getBytes(StandardCharsets.US_ASCII);
            bytes[cursor++] = (byte) encoded.length;
            System.arraycopy(encoded, 0, bytes, cursor, encoded.length);
            cursor += encoded.length;
        }
        int marker = (cursor + 7) & -8;
        buffer.putInt(marker, 0);
        int token = (marker + 11) & -8;
        cursor = token;
        short[] offsets = new short[256];
        for (int index = 0; index < offsets.length; index++) {
            offsets[index] = (short) (cursor - token);
            bytes[cursor++] = (byte) (index >= 32 && index <= 126 ? index : 'x');
            bytes[cursor++] = 0;
        }
        int indexAt = (cursor + 7) & -8;
        for (int index = 0; index < offsets.length; index++)
            buffer.putShort(indexAt + index * 2, offsets[index]);
        int addressAt = (indexAt + 512 + 7) & -8;
        for (int index = 0; index < addresses.length; index++)
            buffer.putLong(addressAt + index * 8, addresses[index]);
        return bytes;
    }

    @Test void symbolNeighborOnlyRunsAndExternalProviderExecutesBeforeBorrowedBuiltIn() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArrayList<String> events = new ArrayList<>();
        ArtifactSource source = bytes(systemMap(), reads, events);
        PreparationOutcome prepOutcome = KernelResources.prepare(KernelSource.systemMap(source));
        PreparedResources prepared = assertInstanceOf(PreparationOutcome.Ready.class,
                prepOutcome, preparationDetail(prepOutcome)).resources();
        try (prepared) {
            SymbolText symbols = prepared.resources().stream().filter(SymbolText.class::isInstance)
                    .map(SymbolText.class::cast).findFirst().orElseThrow();
            int readsBefore = reads.get();
            events.clear();
            FactQuery.SymbolNeighbor query = FactQuery.symbolNeighbor(UInt64.fromBits(0xffff_ffc0_0000_0080L),
                    AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.BEFORE);
            AnalysisRequest request = AnalysisRequest.of(query);
            KernelEvidenceProvider<String> external = new KernelEvidenceProvider<>() {
                @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
                @Override public boolean supports(FactQuery<?> candidate, String input) {
                    return candidate == query;
                }
                @Override public ExtractionOutcome<ProviderFactReport> extract(
                        AnalysisRequest submitted, String input) {
                    events.add("external");
                    return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                            new ExtractionFailure(new StableCode("source.unavailable"),
                                    new StableCode("source.unavailable")));
                }
            };
            ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyzePrepared(
                    request, List.of(symbols), List.of(new ProviderCall<>(external, "selected")));
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
            assertEquals(FactState.FAILED, report.result(query).state());
            assertFalse(report.result(query).candidates().isEmpty(),
                    "the built-in candidate remains visible alongside the external failure");
            FactValue.SymbolNeighborValue neighbor = (FactValue.SymbolNeighborValue)
                    report.result(query).candidates().get(0).value();
            assertEquals("_text", neighbor.aliases().get(0).name());
            assertTrue(events.indexOf("external") >= 0);
            assertTrue(events.indexOf("external") < events.indexOf("read"));
            assertTrue(reads.get() > readsBefore);
            assertEquals(ProviderTerminalState.COMPLETED, report.attempts().get(0).terminal());
            assertEquals(ProviderTerminalState.FAILED, report.attempts().get(1).terminal());
            assertSame(query, report.request().queries().get(0));
        }
    }

    @Test void selectedClosedResourceIsRejectedBeforeAnyBuiltInRead() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(systemMap(), reads, new ArrayList<>());
        PreparationOutcome prepOutcome = KernelResources.prepare(KernelSource.systemMap(source));
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                prepOutcome, preparationDetail(prepOutcome)).resources();
        SymbolText symbols = owner.resources().stream().filter(SymbolText.class::isInstance)
                .map(SymbolText.class::cast).findFirst().orElseThrow();
        owner.close();
        int readsAfterPrepare = reads.get();
        var query = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(symbols));
        var rejected = assertInstanceOf(ExtractionOutcome.Rejected.class, outcome, outcomeDetail(outcome));
        assertEquals(RejectionStage.INPUT_ACQUISITION, rejected.stage());
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertEquals(readsAfterPrepare, reads.get());
    }

    @Test void externalMemberAgreementKeepsBothSourcesButOnlyOneEvidenceFamily() throws Exception {
        var member = FactQuery.memberOffset("foo", "bar", new VerificationPolicy.RequireIndependentFamilies(2));
        var result = analyzeExternalMember(member, 32);
        assertEquals(FactState.VALUE, result.state());
        assertTrue(result.complete());
        assertEquals(1, result.candidates().size());
        var candidate = result.candidates().get(0);
        assertEquals(UInt64.fromBits(4), candidate.value().value());
        assertEquals(2, candidate.evidence().size());
        assertNotSame(candidate.evidence().get(0).source(), candidate.evidence().get(1).source());
        assertTrue(candidate.evidence().stream().allMatch(item -> item.family() == EvidenceFamily.TYPE_INFO));
        assertFalse(candidate.policySatisfied());
        assertFalse(result.usable());
    }

    @Test void externalMemberDisagreementPreservesBothValues() throws Exception {
        var result = analyzeExternalMember(FactQuery.memberOffset("foo", "bar"), 64);
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(List.of(4L, 8L), result.candidates().stream()
                .map(candidate -> candidate.value().value().toBits()).sorted().toList());
        assertFalse(result.usable());
    }

    private static FactResult<FactValue.OffsetValue> analyzeExternalMember(
            FactQuery.MemberOffset member, int externalBitOffset) throws Exception {
        var size = FactQuery.typeSize("foo");
        AtomicInteger extracts = new AtomicInteger();
        KernelEvidenceProvider<BtfTable> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, BtfTable table) {
                return member.equals(query);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, BtfTable table) {
                extracts.incrementAndGet();
                assertEquals(List.of(member), request.queries());
                return KernelExtractors.btf().extract(request, table);
            }
        };
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        var source = countedBytes(tinyBtf(externalBitOffset), opens, closes);
        var local = countedBytes(tinyBtf(32), opens, closes);
        CombinedFactReport report;
        try (var external = assertInstanceOf(PreparationOutcome.Ready.class,
                     KernelResources.prepare(KernelSource.rawBtf(source, BtfTarget.AARCH64_LE))).resources();
             var builtIn = assertInstanceOf(PreparationOutcome.Ready.class,
                     KernelResources.prepare(KernelSource.rawBtf(local, BtfTarget.AARCH64_LE))).resources()) {
            var table = assertInstanceOf(BtfTable.class, external.resources().get(0));
            var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(size, member),
                    builtIn.resources(), List.of(new ProviderCall<>(provider, table)));
            assertInstanceOf(ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome));
            report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
            assertEquals(1, extracts.get());
            assertEquals(2, opens.get());
            assertEquals(0, closes.get());
        }
        assertEquals(2, closes.get());
        assertEquals(2, report.sources().size());
        assertTrue(report.result(size).usable());
        assertEquals(1, report.result(size).candidates().get(0).evidence().size());
        return report.result(member);
    }

    @Test void externalMemberCancellationStopsBeforeNextCallAndBuiltInRead() throws Exception {
        var member = FactQuery.memberOffset("foo", "bar");
        AtomicInteger extracts = new AtomicInteger();
        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) { return member.equals(query); }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                extracts.incrementAndGet();
                assertEquals("first", input);
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            }
        };
        AtomicInteger reads = new AtomicInteger();
        var source = bytes(tinyBtf(), reads, new ArrayList<>());
        try (var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(source, BtfTarget.AARCH64_LE))).resources()) {
            int before = reads.get();
            var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(member), owner.resources(),
                    List.of(new ProviderCall<>(provider, "first"), new ProviderCall<>(provider, "second")));
            assertEquals(new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST), outcome);
            assertEquals(1, extracts.get());
            assertEquals(before, reads.get());
            var retry = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(member), owner.resources());
            assertInstanceOf(ExtractionOutcome.Completed.class, retry, outcomeDetail(retry));
            assertTrue(((ExtractionOutcome.Completed<CombinedFactReport>) retry).report().result(member).usable());
        }
    }

    @Test void preparedBtfResourcesProduceIndependentPerSourceAttempts() throws Exception {
        ArtifactSource firstRoot = bytes(tinyBtf(), new AtomicInteger(), new ArrayList<>());
        ArtifactSource secondRoot = bytes(tinyBtf(), new AtomicInteger(), new ArrayList<>());
        PreparedResources first = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(firstRoot, BtfTarget.AARCH64_LE))).resources();
        PreparedResources second = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(secondRoot, BtfTarget.AARCH64_LE))).resources();
        try (first; second) {
            BtfTable valid = first.resources().stream().filter(BtfTable.class::isInstance)
                    .map(BtfTable.class::cast).findFirst().orElseThrow();
            BtfTable unsupported = second.resources().stream().filter(BtfTable.class::isInstance)
                    .map(BtfTable.class::cast).findFirst().orElseThrow();
            FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                    new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.analyzer().analyzePrepared(request, List.of(valid, unsupported))).report();
            assertUnsupportedCodeAttempt(report);
            assertEquals(2, nonCodeAttempts(report).size());
            assertEquals(2, report.sources().size());
            assertEquals(SourceKind.RAW_BTF, report.sources().get(0).sourceKind());
            assertEquals(SourceKind.RAW_BTF, report.sources().get(1).sourceKind());
            assertNotSame(report.sources().get(0).providerAttempt(), report.sources().get(1).providerAttempt());
            assertEquals(1, report.result(query).candidates().size());
            assertFalse(report.result(query).candidates().isEmpty());
            assertEquals(FactState.VALUE, report.result(query).state());
        }
    }

    @Test void preparedBtfValidAndMalformedResourcesRetainCandidateInEitherOrder() throws Exception {
        byte[] malformedBytes = tinyBtf();
        ByteBuffer.wrap(malformedBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(24 + 16 + 4, 0);
        for (boolean malformedFirst : List.of(false, true)) {
            PreparedResources validOwner = assertInstanceOf(PreparationOutcome.Ready.class,
                    KernelResources.prepare(KernelSource.rawBtf(
                            bytes(tinyBtf(), new AtomicInteger(), new ArrayList<>()), BtfTarget.AARCH64_LE)))
                    .resources();
            PreparedResources malformedOwner = assertInstanceOf(PreparationOutcome.Ready.class,
                    KernelResources.prepare(KernelSource.rawBtf(
                            bytes(malformedBytes, new AtomicInteger(), new ArrayList<>()), BtfTarget.AARCH64_LE)))
                    .resources();
            try (validOwner; malformedOwner) {
                BtfTable valid = validOwner.resources().stream().filter(BtfTable.class::isInstance)
                        .map(BtfTable.class::cast).findFirst().orElseThrow();
                BtfTable malformed = malformedOwner.resources().stream().filter(BtfTable.class::isInstance)
                        .map(BtfTable.class::cast).findFirst().orElseThrow();
                List<KernelResource> selected = malformedFirst
                        ? List.of(malformed, valid) : List.of(valid, malformed);
                FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                        new VerificationPolicy.RequireIndependentFamilies(1));
                CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                        KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), selected)).report();
                assertEquals(FactState.VALUE, report.result(query).state());
                assertEquals(1, report.result(query).candidates().size(),
                        "valid source evidence survives a malformed independent source");
                assertTrue(report.result(query).complete());
                assertTrue(report.result(query).usable());
                assertUnsupportedCodeAttempt(report);
            assertEquals(2, nonCodeAttempts(report).size());
                assertEquals(2, report.sources().size());
                assertEquals(malformedFirst ? SourceState.PARTIAL : SourceState.READY,
                        report.sources().get(0).state());
                assertEquals(malformedFirst ? SourceState.READY : SourceState.PARTIAL,
                        report.sources().get(1).state());
                assertSame(query, report.request().queries().get(0));
            }
        }
    }

    @Test void preparedBtfConflictingCandidatesRemainPerResourceInsteadOfFirstHardAggregation() throws Exception {
        PreparedResources first = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(
                        bytes(tinyBtf(16), new AtomicInteger(), new ArrayList<>()), BtfTarget.AARCH64_LE)))
                .resources();
        PreparedResources second = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(
                        bytes(tinyBtf(32), new AtomicInteger(), new ArrayList<>()), BtfTarget.AARCH64_LE)))
                .resources();
        try (first; second) {
            BtfTable firstTable = first.resources().stream().filter(BtfTable.class::isInstance)
                    .map(BtfTable.class::cast).findFirst().orElseThrow();
            BtfTable secondTable = second.resources().stream().filter(BtfTable.class::isInstance)
                    .map(BtfTable.class::cast).findFirst().orElseThrow();
            FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                    new VerificationPolicy.RequireIndependentFamilies(1));
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query),
                            List.of(firstTable, secondTable))).report();
            assertEquals(FactState.CONFLICT, report.result(query).state());
            assertEquals(2, report.result(query).candidates().size());
            assertEquals(2, report.sources().size());
            assertUnsupportedCodeAttempt(report);
            assertEquals(2, nonCodeAttempts(report).size());
        }
    }

    @Test void preparedAnalyzerPreservesEagerBtfAccessDeniedAsReadFailed() throws Exception {
        byte[] content = tinyBtf();
        AtomicBoolean deny = new AtomicBoolean();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return content.length; }
            @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                if (deny.get()) throw new java.nio.file.AccessDeniedException("denied after preparation");
                return ByteChunk.copyOf(ByteBuffer.wrap(content, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.rawBtf(source, BtfTarget.AARCH64_LE))).resources();
        try (owner) {
            BtfTable table = owner.resources().stream().filter(BtfTable.class::isInstance)
                    .map(BtfTable.class::cast).findFirst().orElseThrow();
            deny.set(true);
            FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                    new VerificationPolicy.RequireIndependentFamilies(1));
            CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(table))).report();
            assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
            assertEquals("input.read_failed", report.sources().get(0).reason().value());
        }
    }

    @Test void preparedImageUsesFullViewAcrossDeclaredSizeMatrix() throws Exception {
        byte[] table = tinyBtf();
        long[] declaredSizes = {0L, 64L, 64L + table.length - 1, 64L + table.length + 8,
                64L + table.length * 2L + 32, Long.MIN_VALUE};
        for (long declaredSize : declaredSizes) {
            byte[] content = arm64ImageWithBtf(declaredSize, table);
            ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
            FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                    new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            PreparationOutcome prepOutcome = KernelResources.prepare(KernelSource.arm64Image(source));
            PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                    prepOutcome, preparationDetail(prepOutcome)).resources();
            try (owner) {
                Arm64Image image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                        .map(Arm64Image.class::cast).findFirst().orElseThrow();
                CombinedFactReport prepared = ((ExtractionOutcome.Completed<CombinedFactReport>)
                        KernelExtractors.analyzer().analyzePrepared(request, List.of(image))).report();
                ProviderFactReport direct = ((ExtractionOutcome.Completed<ProviderFactReport>)
                        KernelExtractors.btf().extract(request, image)).report();
                assertEquals(content.length, image.size());
                assertFalse(prepared.result(query).candidates().isEmpty(),
                        "prepared BTF scans the full Image view for declared size " + Long.toUnsignedString(declaredSize));
                assertFalse(prepared.sources().isEmpty());
                assertEquals(SourceKind.ARM64_IMAGE, prepared.sources().get(0).sourceKind());
                assertFalse(direct.result(query).candidates().isEmpty(),
                        "the explicitly selected prepared image is the same complete view");
                assertEquals(direct.result(query).candidates().size(),
                        prepared.result(query).candidates().size());
            }
        }
    }

    @Test void preparedImageRunsSymbolThenBtfAndReturnsReportUsableAfterOwnerClose() throws Exception {
        byte[] content = arm64ImageWithTrailingBtf();
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(
                        bytes(content, new AtomicInteger(), new ArrayList<>())))).resources();
        CombinedFactReport report;
        FactQuery.MemberOffset btfQuery = FactQuery.memberOffset("foo", List.of("bar"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery.SymbolNeighbor symbolQuery = FactQuery.symbolNeighbor(UInt64.fromBits(0xffff_ffc0_0000_0080L),
                AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.BEFORE);
        try (owner) {
            Arm64Image image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            var outcome = KernelExtractors.analyzer().analyzePrepared(
                    AnalysisRequest.of(symbolQuery, btfQuery), List.of(image));
            report = ((ExtractionOutcome.Completed<CombinedFactReport>) assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
            assertUnsupportedCodeAttempt(report);
            assertEquals(2, nonCodeAttempts(report).size());
            assertEquals(ProviderKind.SYMBOL, nonCodeAttempts(report).get(0).kind());
            assertEquals(ProviderKind.BTF, nonCodeAttempts(report).get(1).kind());
            assertFalse(report.result(btfQuery).candidates().isEmpty());
            assertSame(symbolQuery, report.request().queries().get(0));
            assertSame(btfQuery, report.request().queries().get(1));
        }
        assertEquals(FactState.VALUE, report.result(btfQuery).state());
        assertSame(btfQuery, report.request().queries().get(1));
    }

    @Test void preparedImageObservesSecondBtfWhenItCrossesLegacyDeclaredBoundary() throws Exception {
        byte[] table = tinyBtf();
        int secondOffset = 64 + table.length + 4;
        long declaredSize = secondOffset + table.length / 2L;
        byte[] content = new byte[secondOffset + table.length];
        ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN).putLong(16, declaredSize);
        content[56] = 'A'; content[57] = 'R'; content[58] = 'M'; content[59] = 'd';
        System.arraycopy(table, 0, content, 64, table.length);
        System.arraycopy(table, 0, content, secondOffset, table.length);
        ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
        FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.arm64Image(source))).resources();
        try (owner) {
            Arm64Image image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            CombinedFactReport prepared = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.analyzer().analyzePrepared(request, List.of(image))).report();
            assertEquals(FactState.VALUE, prepared.result(query).state());
            assertEquals(1, prepared.result(query).candidates().size());
            List<FactEvidence> preparedEvidence = prepared.result(query).candidates().get(0).evidence();
            assertEquals(2, preparedEvidence.size());
            assertNotSame(preparedEvidence.get(0).source(), preparedEvidence.get(1).source());
            List<Long> preparedTableOffsets = preparedEvidence.stream().map(evidence -> {
                EvidenceLocation.ViewAndLeaf location = assertInstanceOf(EvidenceLocation.ViewAndLeaf.class,
                        evidence.location());
                ViewProvenance.SingleSourcePath path = assertInstanceOf(ViewProvenance.SingleSourcePath.class,
                        location.provenance());
                return path.steps().stream()
                        .filter(step -> step.operation() == ArtifactConversionOperation.IMAGE_BTF_SLICE)
                        .mapToLong(step -> step.inputOffset().toBits()).findFirst().orElseThrow();
            }).sorted().toList();
            assertEquals(List.of(64L, (long) secondOffset), preparedTableOffsets,
                    "the second complete table is retained past the declared header size");
            ProviderFactReport direct = ((ExtractionOutcome.Completed<ProviderFactReport>)
                    KernelExtractors.btf().extract(request, image)).report();
            assertEquals(FactState.VALUE, direct.result(query).state());
            assertEquals(2, direct.sources().size());
            assertEquals(2, direct.result(query).candidates().get(0).evidence().size());
            assertEquals(preparedTableOffsets, direct.result(query).candidates().get(0).evidence().stream()
                    .map(evidence -> {
                        EvidenceLocation.ViewAndLeaf location = assertInstanceOf(
                                EvidenceLocation.ViewAndLeaf.class, evidence.location());
                        ViewProvenance.SingleSourcePath path = assertInstanceOf(
                                ViewProvenance.SingleSourcePath.class, location.provenance());
                        return path.steps().stream()
                                .filter(step -> step.operation() == ArtifactConversionOperation.IMAGE_BTF_SLICE)
                                .mapToLong(step -> step.inputOffset().toBits()).findFirst().orElseThrow();
                    }).sorted().toList());
        }
    }

    @Test void externalHiddenQueriesArePlannedAndUnsupportedCallsAreNotInvoked() {
        FactQuery.TypeSize unsupportedQuery = FactQuery.typeSize("absent",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger unsupportedCalls = new AtomicInteger();
        KernelEvidenceProvider<String> unsupported = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) { return false; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                unsupportedCalls.incrementAndGet();
                throw new AssertionError("unsupported external provider must not be called");
            }
        };
        var unsupportedOutcome = KernelExtractors.analyzer().analyzePrepared(
                AnalysisRequest.of(unsupportedQuery), List.of(), List.of(new ProviderCall<>(unsupported, "x")));
        CombinedFactReport unsupportedReport = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, unsupportedOutcome,
                        outcomeDetail(unsupportedOutcome))).report();
        assertEquals(0, unsupportedCalls.get());
        assertEquals("analysis.no_matching_query", unsupportedReport.attempts().get(0).reason().value());

        FactQuery.InitializedObject object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery<?> hidden = FactQuery.structLayout(object.scope(), "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<AnalysisRequest> seen = new AtomicReference<>();
        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) {
                return candidate.equals(hidden);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                calls.incrementAndGet();
                seen.set(request);
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyzePrepared(
                AnalysisRequest.of(object), List.of(), List.of(new ProviderCall<>(provider, "external")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome, outcomeDetail(outcome))).report();
        assertEquals(1, calls.get());
        assertEquals(List.of(hidden), seen.get().queries());
        assertEquals(List.of(object), report.request().queries());
        assertEquals(hidden, report.result(object).supportingFacts().get(0).query());
    }

    @Test void externalRunsBeforeClosedPreparedOwnerIsRejected() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArrayList<String> events = new ArrayList<>();
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.systemMap(bytes(systemMap(), reads, events)))).resources();
        SymbolText symbols = owner.resources().stream().filter(SymbolText.class::isInstance)
                .map(SymbolText.class::cast).findFirst().orElseThrow();
        owner.close();
        int afterPrepare = reads.get();
        events.clear();
        FactQuery.SymbolLookup query = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        KernelEvidenceProvider<String> external = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public boolean supports(FactQuery<?> candidate, String input) { return candidate == query; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                events.add("external");
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), List.of(symbols),
                List.of(new ProviderCall<>(external, "external")));
        var rejected = assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertEquals(List.of("external"), events);
        assertEquals(afterPrepare, reads.get());
    }

    @Test void externalProducerMismatchFailsBeforePreparedOwnerAdmission() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(systemMap(), reads, new ArrayList<>());
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.systemMap(source))).resources();
        try (owner) {
            SymbolText symbols = owner.resources().stream().filter(SymbolText.class::isInstance)
                    .map(SymbolText.class::cast).findFirst().orElseThrow();
            int readsAfterPrepare = reads.get();
            FactQuery.SymbolLookup query = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL,
                    new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            ExtractorBuildIdentity wrongProducer = new ExtractorBuildIdentity(DistributionKind.RELEASE,
                    "io.github.other:kernel-symbol-extractor", "0.0.0", "wrong", SourceTreeState.CLEAN);
            KernelEvidenceProvider<String> external = new KernelEvidenceProvider<>() {
                @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
                @Override public boolean supports(FactQuery<?> candidate, String input) { return candidate == query; }
                @Override public ExtractionOutcome<ProviderFactReport> extract(
                        AnalysisRequest submitted, String input) {
                    ProviderFactReport report = io.github.nickji2019.kernelsymbolextractor.api.EngineFactReportFixtures
                            .report(submitted, wrongProducer, ProviderKind.SYMBOL, SourceKind.SYSTEM_MAP,
                                    DetectedFormat.SYMBOL_TEXT, candidate -> null);
                    return new ExtractionOutcome.Completed<>(report);
                }
            };
            var outcome = KernelExtractors.analyzer().analyzePrepared(request, List.of(symbols),
                    List.of(new ProviderCall<>(external, "external")));
            var failed = assertInstanceOf(ExtractionOutcome.Failed.class, outcome, outcomeDetail(outcome));
            assertEquals(FailureStage.RECONCILIATION, failed.stage());
            assertEquals("analysis.failed", failed.failure().code().value());
            assertEquals("analysis.report_invalid", failed.failure().detailCode().value());
            assertEquals(readsAfterPrepare, reads.get());
        }
    }

    @Test void preparedImageBtfUsesCompleteViewWhenDeclaredSizeIsZero() throws Exception {
        byte[] content = arm64ImageWithTrailingBtf();
        ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
        FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        PreparationOutcome prepOutcome = KernelResources.prepare(KernelSource.arm64Image(source));
        PreparedResources owner = assertInstanceOf(PreparationOutcome.Ready.class,
                prepOutcome, preparationDetail(prepOutcome)).resources();
        try (owner) {
            Arm64Image image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            assertEquals(0L, image.declaredImageSize().toBits());
            assertEquals(content.length, image.size());
            CombinedFactReport prepared = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.analyzer().analyzePrepared(request, List.of(image))).report();
            assertFalse(prepared.result(query).candidates().isEmpty());
            assertEquals(SourceKind.ARM64_IMAGE, prepared.sources().get(0).sourceKind());
            ProviderFactReport direct = ((ExtractionOutcome.Completed<ProviderFactReport>)
                    KernelExtractors.btf().extract(request, image)).report();
            assertFalse(direct.result(query).candidates().isEmpty());
            assertEquals(direct.result(query).candidates().size(),
                    prepared.result(query).candidates().size());
        }
    }

    private static String preparationDetail(PreparationOutcome outcome) {
        if (outcome instanceof PreparationOutcome.Failed failed)
            return failed.stage() + "/" + failed.failure().code().value() + "/"
                    + failed.failure().detailCode().value();
        if (outcome instanceof PreparationOutcome.Rejected rejected)
            return rejected.stage() + "/" + rejected.failure().detailCode().value();
        return outcome.toString();
    }

    private static String outcomeDetail(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return failed.stage() + "/" + failed.failure().code().value() + "/"
                    + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return rejected.stage() + "/" + rejected.failure().detailCode().value();
        return outcome.toString();
    }
    private static List<ProviderAttempt> nonCodeAttempts(FactReport report) {
        return report.attempts().stream().filter(attempt -> attempt.kind() != ProviderKind.ARM64_DISASSEMBLY).toList();
    }
    private static void assertUnsupportedCodeAttempt(FactReport report) {
        var code = report.attempts().stream().filter(attempt -> attempt.kind() == ProviderKind.ARM64_DISASSEMBLY).toList();
        assertEquals(1, code.size());
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, code.get(0).terminal());
        assertEquals("code.rule_unsupported", code.get(0).reason().value());
    }

}
