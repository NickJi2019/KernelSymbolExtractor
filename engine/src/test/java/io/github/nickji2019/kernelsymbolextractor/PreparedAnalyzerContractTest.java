/*
 * Verifies prepared analyzer ownership, planning, and evidence behavior across input scenarios.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionOptions;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Tests contracts of the prepared analyzer and its synthetic resources. */
final class PreparedAnalyzerContractTest {
    /** Creates a byte source that counts reads and records lifecycle events. */
    private static ArtifactSource bytes(byte[] content, AtomicInteger reads, List<String> events) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the fixture source length. */
                    @Override
                    public long size() {
                        return content.length;
                    }

                    /** Reads a byte range and records the read. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                        if (offset < 0
                                || length < 1
                                || offset > content.length
                                || length > content.length - offset)
                            throw new java.io.IOException("range");
                        reads.incrementAndGet();
                        events.add("read");
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(content, (int) offset, length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Creates a byte source that counts opens and closes. */
    static ArtifactSource countedBytes(byte[] content, AtomicInteger opens, AtomicInteger closes) {
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                /** Returns the counted source length. */
                @Override
                public long size() {
                    return content.length;
                }

                /** Reads a requested range from the counted source. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                    if (offset < 0
                            || length < 1
                            || offset > content.length
                            || length > content.length - offset)
                        throw new java.io.IOException("range");
                    return ModelSupport.copyBytes(
                            ByteBuffer.wrap(content, (int) offset, length)
                                    .slice()
                                    .asReadOnlyBuffer());
                }

                /** Closes the counted source and increments its close count. */
                @Override
                public void close() {
                    closes.incrementAndGet();
                }
            };
        };
    }

    /** Creates a tagged source that records object-range reads. */
    private static ArtifactSource taggedImageBytes(
            byte[] content, String tag, List<String> objectReads) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the tagged image length. */
                    @Override
                    public long size() {
                        return content.length;
                    }

                    /** Reads image bytes and records the requested object range. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                        if (offset < 0
                                || length < 1
                                || offset > content.length
                                || length > content.length - offset)
                            throw new java.io.IOException("range");
                        if (offset == 2560) objectReads.add(tag);
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(content, (int) offset, length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Builds a minimal image containing the test foo object. */
    private static byte[] tinyImageWithFooObject() {
        byte[] imageBytes = tinyImageWithKallsyms();
        System.arraycopy(tinyFooBtf(), 0, imageBytes, 2048, tinyFooBtf().length);
        ByteBuffer.wrap(imageBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(2560, 0x12345678);
        return imageBytes;
    }

    /** Builds a small System.map fixture for symbol tests. */
    private static byte[] systemMap() {
        return "ffffffc000000000 T _text\nffffffc000000100 T _stext\n"
                .getBytes(StandardCharsets.US_ASCII);
    }

    /** Builds a minimal BTF table fixture. */
    private static byte[] tinyBtf() {
        return tinyBtf(16);
    }

    /** Builds a minimal BTF table with the requested member bit offset. */
    private static byte[] tinyBtf(int memberBitOffset) {
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer output =
                ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        output.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        output.putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        output.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        output.putInt(5).putInt((4 << 24) | 1).putInt(memberBitOffset);
        output.putInt(9).putInt(1).putInt(32);
        output.put(strings);
        ByteBuffer.wrap(output.array())
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(24 + 16 + 12 + 8, memberBitOffset);
        return output.array();
    }

    /** Builds the BTF fixture containing the foo type used by tests. */
    static byte[] tinyFooBtf() {
        ByteBuffer types = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        types.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        types.putInt(5).putInt((4 << 24) | 1).putInt(16);
        types.putInt(9).putInt(1).putInt(0);
        types.putInt(13).putInt((6 << 24) | 1).putInt(4);
        types.putInt(19).putInt(7);
        byte[] typeBytes = java.util.Arrays.copyOf(types.array(), types.position());
        byte[] strings =
                new byte[] {
                    0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0, 'e', 'n', 'u', 'm',
                    'x', 0, 'v', 'a', 'l', 'u', 'e', 0
                };
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        header.putInt(24)
                .putInt(0)
                .putInt(typeBytes.length)
                .putInt(typeBytes.length)
                .putInt(strings.length);
        return ByteBuffer.allocate(header.capacity() + typeBytes.length + strings.length)
                .put(header.array())
                .put(typeBytes)
                .put(strings)
                .array();
    }

    /** Builds an ARM64 image with a BTF table appended after its image data. */
    private static byte[] arm64ImageWithTrailingBtf() {
        return arm64ImageWithBtf(0L, tinyBtf());
    }

    /** Builds an ARM64 image with the specified declared size and trailing tables. */
    private static byte[] arm64ImageWithBtf(long declaredImageSize, byte[]... tables) {
        int payloadSize = 0;
        for (byte[] table : tables) payloadSize += table.length;
        byte[] image = new byte[64 + payloadSize];
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, declaredImageSize);
        image[56] = 'A';
        image[57] = 'R';
        image[58] = 'M';
        image[59] = 'd';
        int offset = 64;
        for (byte[] table : tables) {
            System.arraycopy(table, 0, image, offset, table.length);
            offset += table.length;
        }
        return image;
    }

    /** Runs analysis and returns reports after the kernel source has closed. */
    private static List<FactReport> reportsAfterClose(KernelSource source, AtomicInteger closes)
            throws Exception {
        var request = AnalysisRequest.of(FactQuery.typeSize("int"), FactQuery.typeSize("absent"));
        ProviderFactReport direct;
        CombinedFactReport analyzed;
        try (var owner =
                assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(source))
                        .resources()) {
            assertEquals(1, owner.resources().size());
            direct =
                    completedLookup(
                            KernelExtractors.btf().extract(request, owner.resources().get(0)));
            analyzed =
                    completedLookup(
                            KernelExtractors.analyzer()
                                    .analyzePrepared(request, owner.resources()));
        }
        assertEquals(1, closes.get());
        var merged = completedLookup(KernelExtractors.merge(request, List.of(direct)));
        return List.of(direct, analyzed, merged);
    }

    /** Returns the value from a completed extraction outcome or fails the test. */
    private static <T> T completedLookup(ExtractionOutcome<T> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<T> done) return done.report();
        return fail(outcomeDetail(outcome));
    }

    /** Checks that a report exposes only the intended lookup boundary. */
    private static void assertLookupBoundary(FactReport report) {
        for (var outside :
                List.of(
                        FactQuery.typeSize(
                                "int", new VerificationPolicy.RequireIndependentFamilies(2)),
                        FactQuery.typeSize(FactScope.kernelModule("demo"), "int"))) {
            var failure =
                    assertThrows(ModelConstructionException.class, () -> report.result(outside));
            assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
            assertEquals("query", failure.fieldName());
        }
        var failure = assertThrows(ModelConstructionException.class, () -> report.result(null));
        assertEquals(ModelConstructionException.Reason.NULL_FIELD, failure.reason());
        assertEquals("query", failure.fieldName());
    }

    /** Checks the expected non-candidate state, completeness, attempt, and reason. */
    private static void assertNoCandidate(
            FactResult<?> result, boolean complete, FactAttempt.State attempt, String reason) {
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(complete, result.complete());
        assertFalse(result.usable());
        assertTrue(result.candidates().isEmpty());
        assertEquals(1, result.attempts().size());
        assertEquals(attempt, result.attempts().get(0).state());
        assertEquals(reason, result.attempts().get(0).reason().value());
    }

    /** Builds a small image containing a kallsyms fixture. */
    private static byte[] tinyImageWithKallsyms() {
        byte[] bytes = new byte[4096];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(16, bytes.length);
        bytes[56] = 'A';
        bytes[57] = 'R';
        bytes[58] = 'M';
        bytes[59] = 'd';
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

    /** Analyzes a member offset using an external BTF provider with the supplied offset. */
    private static FactResult<FactValue.OffsetValue> analyzeExternalMember(
            FactQuery.MemberOffset member, int externalBitOffset) throws Exception {
        var size = FactQuery.typeSize("foo");
        AtomicInteger extracts = new AtomicInteger();
        KernelEvidenceProvider<BtfTable> provider =
                new KernelEvidenceProvider<>() {
                    /** Identifies the synthetic external BTF provider. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports whether the provider supports the requested table query. */
                    @Override
                    public boolean supports(FactQuery<?> query, BtfTable table) {
                        return member.equals(query);
                    }

                    /** Returns the external member-offset fact report. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, BtfTable table) {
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
        try (var external =
                        assertInstanceOf(
                                        PreparationOutcome.Ready.class,
                                        KernelResources.prepare(
                                                TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                                .resources();
                var builtIn =
                        assertInstanceOf(
                                        PreparationOutcome.Ready.class,
                                        KernelResources.prepare(
                                                TestSources.rawBtf(local, BtfTarget.AARCH64_LE)))
                                .resources()) {
            var table = assertInstanceOf(BtfTable.class, external.resources().get(0));
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(size, member),
                                    builtIn.resources(),
                                    List.of(new ProviderCall<>(provider, table)));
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

    /** Extracts the detail text from a preparation outcome. */
    private static String preparationDetail(PreparationOutcome outcome) {
        if (outcome instanceof PreparationOutcome.Failed failed)
            return failed.stage()
                    + "/"
                    + failed.failure().code().value()
                    + "/"
                    + failed.failure().detailCode().value();
        if (outcome instanceof PreparationOutcome.Rejected rejected)
            return rejected.stage() + "/" + rejected.failure().detailCode().value();
        return outcome.toString();
    }

    /** Extracts the detail text from an extraction outcome. */
    private static String outcomeDetail(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return failed.stage()
                    + "/"
                    + failed.failure().code().value()
                    + "/"
                    + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return rejected.stage() + "/" + rejected.failure().detailCode().value();
        return outcome.toString();
    }

    /** Checks that a closed BTF table distinguishes missing evidence from an unrequested query. */
    @Test
    void closedTableReportsDistinguishAMissFromAnUnrequestedQuery() throws Exception {
        var opens = new AtomicInteger();
        var closes = new AtomicInteger();
        var source =
                TestSources.rawBtf(
                        countedBytes(tinyFooBtf(), opens, closes), BtfTarget.AARCH64_LE);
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

    /** Checks that a closed image distinguishes absent metadata from an unrequested query. */
    @Test
    void closedImageReportsKeepMissingMetadataDistinctFromAnUnrequestedQuery() throws Exception {
        var opens = new AtomicInteger();
        var closes = new AtomicInteger();
        var source = TestSources.arm64Image(countedBytes(arm64ImageWithBtf(64), opens, closes));
        for (FactReport report : reportsAfterClose(source, closes)) {
            assertLookupBoundary(report);
            for (String name : List.of("int", "absent")) {
                assertNoCandidate(
                        report.result(FactQuery.typeSize(name)),
                        false,
                        FactAttempt.State.UNAVAILABLE,
                        "btf.no_table");
            }
        }
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    /** Checks caller-query no-input results and rejects invalid erased query items. */
    @Test
    void noInputsReturnCallerQueryNoInputAndInvalidErasedItemsAreRejected() {
        FactQuery.TypeSize query =
                FactQuery.typeSize(
                        "type_name", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var outcome = KernelExtractors.analyzer().analyzePrepared(request, List.of());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertSame(query, report.request().queries().get(0));
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
        assertEquals("analysis.no_input", report.result(query).attempts().get(0).reason().value());

        @SuppressWarnings({"rawtypes", "unchecked"})
        List<KernelResource> invalid = (List) List.of("wrong");
        assertEquals(
                "request.invalid",
                assertInstanceOf(
                                ExtractionOutcome.Rejected.class,
                                KernelExtractors.analyzer().analyzePrepared(request, invalid))
                        .failure()
                        .detailCode()
                        .value());
    }

    /** Checks that the test adapter deduplicates only identical input selections. */
    @Test
    void testAdapterDeduplicatesOnlyIdenticalInputSelections() {
        AnalysisRequest request =
                AnalysisRequest.of(
                        FactQuery.typeSize(
                                "unused", new VerificationPolicy.RequireIndependentFamilies(1)));

        AtomicInteger sameFamilyOpens = new AtomicInteger();
        AtomicInteger sameFamilyCloses = new AtomicInteger();
        KernelSource sameFamilySource =
                TestSources.systemMap(countedBytes(systemMap(), sameFamilyOpens, sameFamilyCloses));
        var sameFamilyOutcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(
                                TestSources.inputSystemMap(sameFamilySource),
                                TestSources.inputSystemMap(sameFamilySource)));
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                sameFamilyOutcome,
                outcomeDetail(sameFamilyOutcome));
        assertEquals(1, sameFamilyOpens.get());
        assertEquals(1, sameFamilyCloses.get());

        AtomicInteger familyOpens = new AtomicInteger();
        AtomicInteger familyCloses = new AtomicInteger();
        ArtifactSource sharedFamilySource = countedBytes(systemMap(), familyOpens, familyCloses);
        var familyOutcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(
                                TestSources.inputSystemMap(sharedFamilySource),
                                TestSources.inputProcKallsyms(sharedFamilySource)));
        assertInstanceOf(
                ExtractionOutcome.Completed.class, familyOutcome, outcomeDetail(familyOutcome));
        assertEquals(
                2,
                familyOpens.get(),
                "different source families need independent preparation owners");
        assertEquals(2, familyCloses.get());

        AtomicInteger declarationOpens = new AtomicInteger();
        AtomicInteger declarationCloses = new AtomicInteger();
        ArtifactSource sharedDeclarationSource =
                countedBytes(systemMap(), declarationOpens, declarationCloses);
        var declarationOutcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(
                                TestSources.inputKallsymsText(
                                        sharedDeclarationSource, AddressSpace.STATIC_VIRTUAL),
                                TestSources.inputKallsymsText(
                                        sharedDeclarationSource, AddressSpace.RUNTIME_VIRTUAL)));
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                declarationOutcome,
                outcomeDetail(declarationOutcome));
        assertEquals(
                2,
                declarationOpens.get(),
                "different declared coordinates need independent owners");
        assertEquals(2, declarationCloses.get());
    }

    /** Checks explicit mapping requirements and ordering of prepared-image static data. */
    @Test
    void preparedImageStaticDataRequiresAnExplicitMappingAndRunsAfterEarlyProviders()
            throws Exception {
        byte[] imageBytes = arm64ImageWithBtf(0L);
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(imageBytes, reads, new ArrayList<>());
        FactQuery.InitializedObject object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(object);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        PreparedResources unselectedOwner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        try (PreparedResources owner = ready.resources();
                PreparedResources ignored = unselectedOwner) {
            Arm64Image image =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            Arm64Image unselectedImage =
                    ignored.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            var noMappingOutcome =
                    KernelExtractors.analyzer().analyzePrepared(request, List.of(image));
            CombinedFactReport withoutMapping =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            noMappingOutcome,
                                            outcomeDetail(noMappingOutcome)))
                            .report();
            assertFalse(
                    withoutMapping.attempts().stream()
                            .anyMatch(attempt -> attempt.kind() == ProviderKind.STATIC_DATA));

            var unselectedMappingOutcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(image),
                                    Map.of(unselectedImage, UInt64.fromBits(0)),
                                    List.of());
            CombinedFactReport unselectedMapping =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            unselectedMappingOutcome,
                                            outcomeDetail(unselectedMappingOutcome)))
                            .report();
            assertFalse(
                    unselectedMapping.attempts().stream()
                            .anyMatch(attempt -> attempt.kind() == ProviderKind.STATIC_DATA));

            var mappedOutcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(image),
                                    Map.of(image, UInt64.fromBits(0)),
                                    List.of());
            CombinedFactReport mapped =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            mappedOutcome,
                                            outcomeDetail(mappedOutcome)))
                            .report();
            assertEquals(List.of(object), mapped.request().queries());
            assertTrue(
                    mapped.attempts().stream()
                            .anyMatch(
                                    attempt ->
                                            attempt.kind() == ProviderKind.STATIC_DATA
                                                    && attempt.reason()
                                                            .value()
                                                            .equals("static.not_opened")));
        }
    }

    /** Checks that mapping validation happens before any external provider call. */
    @Test
    void preparedImageMappingValidationPrecedesExternalProviders() {
        FactQuery.TypeSize query =
                FactQuery.typeSize(
                        "type_name", new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger calls = new AtomicInteger();
        KernelEvidenceProvider<String> external =
                new KernelEvidenceProvider<>() {
                    /** Identifies the external provider used for mapping validation. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports support for the candidate string input. */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return true;
                    }

                    /** Returns the external provider report for the mapping scenario. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        calls.incrementAndGet();
                        throw new AssertionError(
                                "invalid image mapping must fail before provider execution");
                    }
                };
        Map raw = new java.util.HashMap();
        raw.put("not-an-image", UInt64.fromBits(0));
        var outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(query),
                                List.of(),
                                raw,
                                List.of(new ProviderCall<>(external, "external")));
        assertEquals(
                "request.invalid",
                assertInstanceOf(ExtractionOutcome.Rejected.class, outcome)
                        .failure()
                        .detailCode()
                        .value());
        assertEquals(0, calls.get());

        raw.clear();
        raw.put(null, UInt64.fromBits(0));
        var nullKey =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(query),
                                List.of(),
                                raw,
                                List.of(new ProviderCall<>(external, "external")));
        assertEquals(
                "request.invalid",
                assertInstanceOf(ExtractionOutcome.Rejected.class, nullKey)
                        .failure()
                        .detailCode()
                        .value());
        raw.clear();
        raw.put("not-an-image", "not-an-offset");
        var invalidOffset =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(query),
                                List.of(),
                                raw,
                                List.of(new ProviderCall<>(external, "external")));
        assertEquals(
                "request.invalid",
                assertInstanceOf(ExtractionOutcome.Rejected.class, invalidOffset)
                        .failure()
                        .detailCode()
                        .value());
        assertEquals(0, calls.get());
    }

    @Test
    void mappedImageUsesSeparateLayoutRootAndCommitsEarlyAttemptsOnce() throws Exception {
        var bytes = tinyImageWithKallsyms();
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(2560, 0x12345678);
        var reads = new ArrayList<String>();
        var source = TestSources.arm64Image(taggedImageBytes(bytes, "image", reads));
        var layout = TestSources.rawBtf(
                bytes(tinyFooBtf(), new AtomicInteger(), new ArrayList<>()), BtfTarget.AARCH64_LE);
        try (var images = assertInstanceOf(PreparationOutcome.Ready.class,
                        KernelResources.prepare(source)).resources();
                var tables = assertInstanceOf(PreparationOutcome.Ready.class,
                        KernelResources.prepare(layout)).resources()) {
            var image = images.resources().stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).findFirst().orElseThrow();
            var table = assertInstanceOf(BtfTable.class, tables.resources().get(0));
            var object = FactQuery.initializedObject("foo_obj", "foo");
            var request = AnalysisRequest.of(object);
            var selected = List.<KernelResource>of(image, table);
            var analyzer = KernelExtractors.analyzer();
            var early = assertInstanceOf(CombinedFactReport.class, assertInstanceOf(
                    ExtractionOutcome.Completed.class, analyzer.analyzePrepared(request, selected)).report());
            var kinds = early.attempts().stream().map(ProviderAttempt::kind).toList();
            assertEquals(List.of(ProviderKind.SYMBOL, ProviderKind.BTF, ProviderKind.BTF), kinds);
            assertEquals(2, early.result(object).supportingFacts().size());
            assertTrue(reads.isEmpty());

            for (long offset : new long[] {-1L, 512L}) {
                var outcome = analyzer.analyzePrepared(request, selected,
                        Map.of(image, UInt64.fromBits(offset)), List.of());
                var report = assertInstanceOf(CombinedFactReport.class,
                        assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report());
                var expected = new ArrayList<>(kinds);
                expected.add(ProviderKind.STATIC_DATA);
                assertEquals(expected, report.attempts().stream().map(ProviderAttempt::kind).toList());
                var result = report.result(object);
                if (offset == -1L) {
                    assertTrue(result.candidates().isEmpty());
                    assertEquals("static.object_out_of_range", result.attempts().get(0).reason().value());
                    assertTrue(reads.isEmpty());
                } else {
                    assertTrue(result.usable());
                    assertEquals(List.of("image"), reads);
                }
            }
        }
    }

    /** Checks that prepared-image static data uses the phase-one dependency snapshot. */
    @Test
    void preparedImageStaticDataConsumesThePhaseOneDependencySnapshot() throws Exception {
        byte[] imageBytes = tinyImageWithFooObject();
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(imageBytes, reads, new ArrayList<>());
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.InitializedObject object = FactQuery.initializedObject("foo_obj", "foo", policy);
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), "foo", policy);
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(object.scope(), "foo_obj", AddressSpace.TEXT_RELATIVE, policy);

        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image preparedImage =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            AnalysisRequest request = AnalysisRequest.of(object);
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(preparedImage),
                                    Map.of(preparedImage, UInt64.fromBits(512)),
                                    List.of());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcomeDetail(outcome)))
                            .report();
            FactResult<?> result = report.result(object);
            assertTrue(
                    result.usable(),
                    () ->
                            "state="
                                    + result.state()
                                    + " attempts="
                                    + result.attempts()
                                    + " providers="
                                    + report.attempts().stream()
                                            .map(
                                                    attempt ->
                                                            attempt.kind()
                                                                    + "/"
                                                                    + attempt.reason().value())
                                            .toList()
                                    + " supports="
                                    + result.supportingFacts().stream()
                                            .map(
                                                    fact ->
                                                            fact.query()
                                                                    + "/"
                                                                    + fact.result().state()
                                                                    + "/"
                                                                    + fact.result()
                                                                            .candidates()
                                                                            .size())
                                            .toList());
            assertTrue(
                    result.candidates().stream()
                            .anyMatch(
                                    candidate -> {
                                        FactValue.InitializedObjectValue value =
                                                (FactValue.InitializedObjectValue)
                                                        candidate.value();
                                        MemberResult.Value member =
                                                (MemberResult.Value)
                                                        value.value().members().get(0).read();
                                        return ((InitializedValue.IntegerValue) member.value())
                                                        .bits()
                                                        .toBits()
                                                == 0x12345678L;
                                    }));
            assertTrue(
                    result.candidates().stream()
                            .flatMap(candidate -> candidate.evidence().stream())
                            .anyMatch(
                                    evidence ->
                                            evidence.providerKind() == ProviderKind.STATIC_DATA
                                                    && evidence.sourceKind()
                                                            == SourceKind.ARM64_IMAGE));
            assertTrue(
                    result.supportingFacts().stream()
                            .anyMatch(fact -> fact.query().equals(layout)));
            assertTrue(
                    result.supportingFacts().stream()
                            .anyMatch(fact -> fact.query().equals(symbol)));
            for (SupportingFact<?> support : result.supportingFacts()) {
                FactResult<?> dependencyResult = support.result();
                assertEquals(1, dependencyResult.candidates().size());
                ValueCandidate<?> finalCandidate = dependencyResult.candidates().get(0);
                List<SupportObservation> linked =
                        result.candidates().get(0).evidence().stream()
                                .filter(
                                        evidence ->
                                                evidence.providerKind() == ProviderKind.STATIC_DATA)
                                .flatMap(evidence -> evidence.supports().stream())
                                .filter(
                                        candidateSupport ->
                                                candidateSupport.query().equals(support.query()))
                                .toList();
                assertFalse(linked.isEmpty());
                for (SupportObservation supportObservation : linked) {
                    DependencyLink dependencyLink =
                            supportObservation.dependencyLink().orElseThrow();
                    assertSame(
                            support.query(),
                            dependencyLink.query(),
                            "the final graph retains the planned query identity");
                    ValueCandidate<?> snapshotCandidate = dependencyLink.candidate();
                    assertNotSame(
                            finalCandidate,
                            snapshotCandidate,
                            "final regrouping may rebuild a candidate while the link retains its phase-one snapshot");
                    assertEquals(finalCandidate.value(), snapshotCandidate.value());
                    assertEquals(finalCandidate.evidenceLevel(), snapshotCandidate.evidenceLevel());
                    assertEquals(
                            finalCandidate.policySatisfied(), snapshotCandidate.policySatisfied());
                    assertEquals(
                            finalCandidate.evidence().size(), snapshotCandidate.evidence().size());
                    for (int index = 0; index < finalCandidate.evidence().size(); index++) {
                        CandidateEvidence finalEvidence =
                                (CandidateEvidence) finalCandidate.evidence().get(index);
                        CandidateEvidence snapshotEvidence =
                                (CandidateEvidence) snapshotCandidate.evidence().get(index);
                        assertSame(finalEvidence.source(), snapshotEvidence.source());
                        assertEquals(finalEvidence.providerKind(), snapshotEvidence.providerKind());
                        assertEquals(finalEvidence.location(), snapshotEvidence.location());
                    }
                }
            }
        }
    }

    /** Checks that repeated mapped image occurrences share dependencies while retaining order. */
    @Test
    void repeatedMappedImageOccurrencesShareOneDependencySnapshotAndKeepOrder() throws Exception {
        List<String> objectReads = new ArrayList<>();
        PreparedResources firstOwner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.arm64Image(
                                                taggedImageBytes(
                                                        tinyImageWithFooObject(),
                                                        "first",
                                                        objectReads))))
                        .resources();
        PreparedResources secondOwner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.arm64Image(
                                                taggedImageBytes(
                                                        tinyImageWithFooObject(),
                                                        "second",
                                                        objectReads))))
                        .resources();
        try (firstOwner;
                secondOwner) {
            Arm64Image first =
                    firstOwner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            Arm64Image second =
                    secondOwner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            FactQuery.InitializedObject object =
                    FactQuery.initializedObject(
                            "foo_obj", "foo", new VerificationPolicy.RequireIndependentFamilies(1));
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(object),
                                    List.of(first, second, first),
                                    Map.of(
                                            first,
                                            UInt64.fromBits(512),
                                            second,
                                            UInt64.fromBits(512)),
                                    List.of());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcomeDetail(outcome)))
                            .report();
            assertEquals(List.of("first", "second", "first"), objectReads);
            FactResult<?> result = report.result(object);
            assertTrue(result.usable());
            assertEquals(1, result.candidates().size());
            List<FactEvidence> staticEvidence =
                    result.candidates().get(0).evidence().stream()
                            .filter(evidence -> evidence.providerKind() == ProviderKind.STATIC_DATA)
                            .toList();
            assertEquals(3, staticEvidence.size());
            assertEquals(
                    3,
                    report.attempts().stream()
                            .filter(attempt -> attempt.kind() == ProviderKind.STATIC_DATA)
                            .count());

            Map<FactKind, ValueCandidate<?>> snapshotByKind =
                    new java.util.EnumMap<>(FactKind.class);
            for (FactEvidence evidence : staticEvidence) {
                for (SupportObservation support : evidence.supports()) {
                    ValueCandidate<?> prior =
                            snapshotByKind.putIfAbsent(
                                    support.query().factKind(),
                                    support.dependencyLink().orElseThrow().candidate());
                    if (prior != null)
                        assertSame(
                                prior,
                                support.dependencyLink().orElseThrow().candidate(),
                                "all mapped occurrences must consume the same phase-one dependency snapshot");
                }
            }
            assertEquals(2, snapshotByKind.size());
        }
    }

    /**
     * Checks that an external static-data attempt stops the built-in phase without losing earlier
     * evidence.
     */
    @Test
    void externalStaticDataAttemptStopsBuiltInPhaseWithoutDroppingPhaseOneEvidence()
            throws Exception {
        byte[] imageBytes = tinyImageWithFooObject();
        ArtifactSource source = bytes(imageBytes, new AtomicInteger(), new ArrayList<>());
        PreparedResources prepared =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        try (prepared) {
            Arm64Image image =
                    prepared.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            FactQuery.InitializedObject object =
                    FactQuery.initializedObject(
                            "foo_obj", "foo", new VerificationPolicy.RequireIndependentFamilies(1));
            KernelEvidenceProvider<String> externalStaticData =
                    new KernelEvidenceProvider<>() {
                        /** Identifies the external static-data provider. */
                        @Override
                        public ProviderKind kind() {
                            return ProviderKind.STATIC_DATA;
                        }

                        /** Reports whether the provider accepts a query and input. */
                        @Override
                        public boolean supports(FactQuery<?> query, String input) {
                            return query.equals(object);
                        }

                        /** Returns the provider report used to terminate the static-data phase. */
                        @Override
                        public ExtractionOutcome<ProviderFactReport> extract(
                                AnalysisRequest request, String input) {
                            return new ExtractionOutcome.Rejected<>(
                                    RejectionStage.INPUT_ACQUISITION,
                                    new ExtractionFailure(
                                            new StableCode("source.unavailable"),
                                            new StableCode("source.external_static_data")));
                        }
                    };
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(object),
                                    List.of(image),
                                    Map.of(image, UInt64.fromBits(512)),
                                    List.of(new ProviderCall<>(externalStaticData, "external")));
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcomeDetail(outcome)))
                            .report();
            List<ProviderAttempt> staticAttempts =
                    report.attempts().stream()
                            .filter(attempt -> attempt.kind() == ProviderKind.STATIC_DATA)
                            .toList();
            assertEquals(2, staticAttempts.size());
            assertTrue(
                    staticAttempts.stream()
                            .anyMatch(
                                    attempt ->
                                            attempt.reason()
                                                    .value()
                                                    .equals("source.external_static_data")));
            assertTrue(
                    staticAttempts.stream()
                            .anyMatch(
                                    attempt ->
                                            attempt.reason()
                                                    .value()
                                                    .equals("static.dependency_invalid")));
            assertEquals(FactState.FAILED, report.result(object).state());
            assertEquals(
                    List.of(FactKind.STRUCT_LAYOUT, FactKind.SYMBOL_LOOKUP),
                    report.result(object).supportingFacts().stream()
                            .map(support -> support.query().factKind())
                            .toList());
            assertTrue(
                    report.result(object).supportingFacts().stream()
                            .allMatch(
                                    support ->
                                            !support.result().candidates().isEmpty()
                                                    && support.result().candidates().stream()
                                                            .flatMap(
                                                                    candidate ->
                                                                            candidate
                                                                                    .evidence()
                                                                                    .stream())
                                                            .anyMatch(
                                                                    evidence ->
                                                                            evidence.providerKind()
                                                                                            == ProviderKind
                                                                                                    .BTF
                                                                                    || evidence
                                                                                                    .providerKind()
                                                                                            == ProviderKind
                                                                                                    .SYMBOL)));
        }
    }

    /** Checks symbol-neighbor planning and that external work precedes borrowed built-in work. */
    @Test
    void symbolNeighborOnlyRunsAndExternalProviderExecutesBeforeBorrowedBuiltIn() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArrayList<String> events = new ArrayList<>();
        ArtifactSource source = bytes(systemMap(), reads, events);
        PreparationOutcome prepOutcome = KernelResources.prepare(TestSources.systemMap(source));
        PreparedResources prepared =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                prepOutcome,
                                preparationDetail(prepOutcome))
                        .resources();
        try (prepared) {
            SymbolText symbols =
                    prepared.resources().stream()
                            .filter(SymbolText.class::isInstance)
                            .map(SymbolText.class::cast)
                            .findFirst()
                            .orElseThrow();
            int readsBefore = reads.get();
            events.clear();
            FactQuery.SymbolNeighbor query =
                    FactQuery.symbolNeighbor(
                            UInt64.fromBits(0xffff_ffc0_0000_0080L),
                            AddressSpace.STATIC_VIRTUAL,
                            SymbolNeighborDirection.BEFORE);
            AnalysisRequest request = AnalysisRequest.of(query);
            KernelEvidenceProvider<String> external =
                    new KernelEvidenceProvider<>() {
                        /** Identifies the external neighbor provider. */
                        @Override
                        public ProviderKind kind() {
                            return ProviderKind.SYMBOL;
                        }

                        /** Reports support for the candidate neighbor query. */
                        @Override
                        public boolean supports(FactQuery<?> candidate, String input) {
                            return candidate == query;
                        }

                        /** Returns the external neighbor provider report. */
                        @Override
                        public ExtractionOutcome<ProviderFactReport> extract(
                                AnalysisRequest submitted, String input) {
                            events.add("external");
                            return new ExtractionOutcome.Rejected<>(
                                    RejectionStage.INPUT_ACQUISITION,
                                    new ExtractionFailure(
                                            new StableCode("source.unavailable"),
                                            new StableCode("source.unavailable")));
                        }
                    };
            ExtractionOutcome<CombinedFactReport> outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(symbols),
                                    List.of(new ProviderCall<>(external, "selected")));
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcomeDetail(outcome)))
                            .report();
            assertEquals(FactState.FAILED, report.result(query).state());
            assertFalse(
                    report.result(query).candidates().isEmpty(),
                    "the built-in candidate remains visible alongside the external failure");
            FactValue.SymbolNeighborValue neighbor =
                    report.result(query).candidates().get(0).value();
            assertEquals("_text", neighbor.aliases().get(0).name());
            assertTrue(events.contains("external"));
            assertTrue(events.indexOf("external") < events.indexOf("read"));
            assertTrue(reads.get() > readsBefore);
            assertEquals(ProviderTerminalState.COMPLETED, report.attempts().get(0).terminal());
            assertEquals(ProviderTerminalState.FAILED, report.attempts().get(1).terminal());
            assertSame(query, report.request().queries().get(0));
        }
    }

    /** Checks that a selected closed resource is rejected before built-in reads begin. */
    @Test
    void selectedClosedResourceIsRejectedBeforeAnyBuiltInRead() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(systemMap(), reads, new ArrayList<>());
        PreparationOutcome prepOutcome = KernelResources.prepare(TestSources.systemMap(source));
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                prepOutcome,
                                preparationDetail(prepOutcome))
                        .resources();
        SymbolText symbols =
                owner.resources().stream()
                        .filter(SymbolText.class::isInstance)
                        .map(SymbolText.class::cast)
                        .findFirst()
                        .orElseThrow();
        owner.close();
        int readsAfterPrepare = reads.get();
        var query =
                FactQuery.symbol(
                        "_text",
                        AddressSpace.STATIC_VIRTUAL,
                        new VerificationPolicy.RequireIndependentFamilies(1));
        var outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(AnalysisRequest.of(query), List.of(symbols));
        var rejected =
                assertInstanceOf(ExtractionOutcome.Rejected.class, outcome, outcomeDetail(outcome));
        assertEquals(RejectionStage.INPUT_ACQUISITION, rejected.stage());
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertEquals(readsAfterPrepare, reads.get());
    }

    /** Checks that agreeing external member evidence retains both sources in one family. */
    @Test
    void externalMemberAgreementKeepsBothSourcesButOnlyOneEvidenceFamily() throws Exception {
        var member =
                FactQuery.memberOffset(
                        "foo", "bar", new VerificationPolicy.RequireIndependentFamilies(2));
        var result = analyzeExternalMember(member, 32);
        assertEquals(FactState.VALUE, result.state());
        assertTrue(result.complete());
        assertEquals(1, result.candidates().size());
        var candidate = result.candidates().get(0);
        assertEquals(UInt64.fromBits(4), candidate.value().value());
        assertEquals(2, candidate.evidence().size());
        assertNotSame(candidate.evidence().get(0).source(), candidate.evidence().get(1).source());
        assertTrue(
                candidate.evidence().stream()
                        .allMatch(item -> item.family() == EvidenceFamily.TYPE_INFO));
        assertFalse(candidate.policySatisfied());
        assertFalse(result.usable());
    }

    /** Checks that prepared BTF resources produce independent per-source attempts. */
    @Test
    void preparedBtfResourcesProduceIndependentPerSourceAttempts() throws Exception {
        ArtifactSource firstRoot = bytes(tinyBtf(), new AtomicInteger(), new ArrayList<>());
        ArtifactSource secondRoot = bytes(tinyBtf(), new AtomicInteger(), new ArrayList<>());
        PreparedResources first =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(firstRoot, BtfTarget.AARCH64_LE)))
                        .resources();
        PreparedResources second =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(secondRoot, BtfTarget.AARCH64_LE)))
                        .resources();
        try (first;
                second) {
            BtfTable valid =
                    first.resources().stream()
                            .filter(BtfTable.class::isInstance)
                            .map(BtfTable.class::cast)
                            .findFirst()
                            .orElseThrow();
            BtfTable unsupported =
                    second.resources().stream()
                            .filter(BtfTable.class::isInstance)
                            .map(BtfTable.class::cast)
                            .findFirst()
                            .orElseThrow();
            FactQuery.MemberOffset query =
                    FactQuery.memberOffset(
                            "foo",
                            List.of("bar"),
                            new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.analyzer()
                                            .analyzePrepared(request, List.of(valid, unsupported)))
                            .report();
            assertEquals(2, report.attempts().size());
            assertEquals(2, report.sources().size());
            assertEquals(SourceKind.RAW_BTF, report.sources().get(0).sourceKind());
            assertEquals(SourceKind.RAW_BTF, report.sources().get(1).sourceKind());
            assertNotSame(
                    report.sources().get(0).providerAttempt(),
                    report.sources().get(1).providerAttempt());
            assertEquals(1, report.result(query).candidates().size());
            assertFalse(report.result(query).candidates().isEmpty());
            assertEquals(FactState.VALUE, report.result(query).state());
        }
    }

    /** Checks that valid and malformed BTF resources retain candidates in either input order. */
    @Test
    void preparedBtfValidAndMalformedResourcesRetainCandidateInEitherOrder() throws Exception {
        byte[] malformedBytes = tinyBtf();
        ByteBuffer.wrap(malformedBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(24 + 16 + 4, 0);
        for (boolean malformedFirst : List.of(false, true)) {
            PreparedResources validOwner =
                    assertInstanceOf(
                                    PreparationOutcome.Ready.class,
                                    KernelResources.prepare(
                                            TestSources.rawBtf(
                                                    bytes(
                                                            tinyBtf(),
                                                            new AtomicInteger(),
                                                            new ArrayList<>()),
                                                    BtfTarget.AARCH64_LE)))
                            .resources();
            PreparedResources malformedOwner =
                    assertInstanceOf(
                                    PreparationOutcome.Ready.class,
                                    KernelResources.prepare(
                                            TestSources.rawBtf(
                                                    bytes(
                                                            malformedBytes,
                                                            new AtomicInteger(),
                                                            new ArrayList<>()),
                                                    BtfTarget.AARCH64_LE)))
                            .resources();
            try (validOwner;
                    malformedOwner) {
                BtfTable valid =
                        validOwner.resources().stream()
                                .filter(BtfTable.class::isInstance)
                                .map(BtfTable.class::cast)
                                .findFirst()
                                .orElseThrow();
                BtfTable malformed =
                        malformedOwner.resources().stream()
                                .filter(BtfTable.class::isInstance)
                                .map(BtfTable.class::cast)
                                .findFirst()
                                .orElseThrow();
                List<KernelResource> selected =
                        malformedFirst ? List.of(malformed, valid) : List.of(valid, malformed);
                FactQuery.MemberOffset query =
                        FactQuery.memberOffset(
                                "foo",
                                List.of("bar"),
                                new VerificationPolicy.RequireIndependentFamilies(1));
                CombinedFactReport report =
                        ((ExtractionOutcome.Completed<CombinedFactReport>)
                                        KernelExtractors.analyzer()
                                                .analyzePrepared(
                                                        AnalysisRequest.of(query), selected))
                                .report();
                assertEquals(FactState.VALUE, report.result(query).state());
                assertEquals(
                        1,
                        report.result(query).candidates().size(),
                        "valid source evidence survives a malformed independent source");
                assertTrue(report.result(query).complete());
                assertTrue(report.result(query).usable());
                assertEquals(2, report.attempts().size());
                assertEquals(2, report.sources().size());
                assertEquals(
                        malformedFirst ? SourceState.PARTIAL : SourceState.READY,
                        report.sources().get(0).state());
                assertEquals(
                        malformedFirst ? SourceState.READY : SourceState.PARTIAL,
                        report.sources().get(1).state());
                assertSame(query, report.request().queries().get(0));
            }
        }
    }

    /** Checks that conflicting BTF candidates remain attached to each resource. */
    @Test
    void preparedBtfConflictingCandidatesRemainPerResourceInsteadOfFirstHardAggregation()
            throws Exception {
        PreparedResources first =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(
                                                bytes(
                                                        tinyBtf(16),
                                                        new AtomicInteger(),
                                                        new ArrayList<>()),
                                                BtfTarget.AARCH64_LE)))
                        .resources();
        PreparedResources second =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(
                                                bytes(
                                                        tinyBtf(32),
                                                        new AtomicInteger(),
                                                        new ArrayList<>()),
                                                BtfTarget.AARCH64_LE)))
                        .resources();
        try (first;
                second) {
            BtfTable firstTable =
                    first.resources().stream()
                            .filter(BtfTable.class::isInstance)
                            .map(BtfTable.class::cast)
                            .findFirst()
                            .orElseThrow();
            BtfTable secondTable =
                    second.resources().stream()
                            .filter(BtfTable.class::isInstance)
                            .map(BtfTable.class::cast)
                            .findFirst()
                            .orElseThrow();
            FactQuery.MemberOffset query =
                    FactQuery.memberOffset(
                            "foo",
                            List.of("bar"),
                            new VerificationPolicy.RequireIndependentFamilies(1));
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.analyzer()
                                            .analyzePrepared(
                                                    AnalysisRequest.of(query),
                                                    List.of(firstTable, secondTable)))
                            .report();
            assertEquals(FactState.CONFLICT, report.result(query).state());
            assertEquals(2, report.result(query).candidates().size());
            assertEquals(2, report.sources().size());
            assertEquals(2, report.attempts().size());
        }
    }

    /** Checks that disagreement between external member providers preserves both values. */
    @Test
    void externalMemberDisagreementPreservesBothValues() throws Exception {
        var result = analyzeExternalMember(FactQuery.memberOffset("foo", "bar"), 64);
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(
                List.of(4L, 8L),
                result.candidates().stream()
                        .map(candidate -> candidate.value().value().toBits())
                        .sorted()
                        .toList());
        assertFalse(result.usable());
    }

    /** Checks that cancellation stops before the next provider call and built-in read. */
    @Test
    void externalMemberCancellationStopsBeforeNextCallAndBuiltInRead() throws Exception {
        var member = FactQuery.memberOffset("foo", "bar");
        AtomicInteger extracts = new AtomicInteger();
        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /**
                     * Identifies the external member provider used in the cancellation scenario.
                     */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports whether the provider supports the requested member query. */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return member.equals(query);
                    }

                    /** Returns the provider report used for cancellation handling. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        extracts.incrementAndGet();
                        assertEquals("first", input);
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    }
                };
        AtomicInteger reads = new AtomicInteger();
        var source = bytes(tinyBtf(), reads, new ArrayList<>());
        try (var owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                        .resources()) {
            int before = reads.get();
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(member),
                                    owner.resources(),
                                    List.of(
                                            new ProviderCall<>(provider, "first"),
                                            new ProviderCall<>(provider, "second")));
            assertEquals(
                    new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST), outcome);
            assertEquals(1, extracts.get());
            assertEquals(before, reads.get());
            var retry =
                    KernelExtractors.analyzer()
                            .analyzePrepared(AnalysisRequest.of(member), owner.resources());
            assertInstanceOf(ExtractionOutcome.Completed.class, retry, outcomeDetail(retry));
            assertTrue(
                    ((ExtractionOutcome.Completed<CombinedFactReport>) retry)
                            .report()
                            .result(member)
                            .usable());
        }
    }

    /** Checks symbol then BTF execution and report usability after the owner closes. */
    @Test
    void preparedImageRunsSymbolThenBtfAndReturnsReportUsableAfterOwnerClose() throws Exception {
        byte[] content = arm64ImageWithTrailingBtf();
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.arm64Image(
                                                bytes(
                                                        content,
                                                        new AtomicInteger(),
                                                        new ArrayList<>()))))
                        .resources();
        CombinedFactReport report;
        FactQuery.MemberOffset btfQuery =
                FactQuery.memberOffset(
                        "foo",
                        List.of("bar"),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery.SymbolNeighbor symbolQuery =
                FactQuery.symbolNeighbor(
                        UInt64.fromBits(0xffff_ffc0_0000_0080L),
                        AddressSpace.STATIC_VIRTUAL,
                        SymbolNeighborDirection.BEFORE);
        try (owner) {
            Arm64Image image =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(symbolQuery, btfQuery), List.of(image));
            report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcomeDetail(outcome)))
                            .report();
            assertEquals(2, report.attempts().size());
            assertEquals(ProviderKind.SYMBOL, report.attempts().get(0).kind());
            assertEquals(ProviderKind.BTF, report.attempts().get(1).kind());
            assertFalse(report.result(btfQuery).candidates().isEmpty());
            assertSame(symbolQuery, report.request().queries().get(0));
            assertSame(btfQuery, report.request().queries().get(1));
        }
        assertEquals(FactState.VALUE, report.result(btfQuery).state());
        assertSame(btfQuery, report.request().queries().get(1));
    }

    /** Checks that eager BTF access denial remains classified as a read failure. */
    @Test
    void preparedAnalyzerPreservesEagerBtfAccessDeniedAsReadFailed() throws Exception {
        byte[] content = tinyBtf();
        AtomicBoolean deny = new AtomicBoolean();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the access-denied fixture source. */
                            @Override
                            public long size() {
                                return content.length;
                            }

                            /** Reads the requested fixture bytes and may throw an I/O error. */
                            @Override
                            public ByteBuffer readFully(long offset, int length)
                                    throws java.io.IOException {
                                if (deny.get())
                                    throw new java.nio.file.AccessDeniedException(
                                            "denied after preparation");
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(content, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                        .resources();
        try (owner) {
            BtfTable table =
                    owner.resources().stream()
                            .filter(BtfTable.class::isInstance)
                            .map(BtfTable.class::cast)
                            .findFirst()
                            .orElseThrow();
            deny.set(true);
            FactQuery.MemberOffset query =
                    FactQuery.memberOffset(
                            "foo",
                            List.of("bar"),
                            new VerificationPolicy.RequireIndependentFamilies(1));
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.analyzer()
                                            .analyzePrepared(
                                                    AnalysisRequest.of(query), List.of(table)))
                            .report();
            assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
            assertEquals("input.read_failed", report.sources().get(0).reason().value());
        }
    }

    /** Checks prepared-image behavior across declared-size and view-size combinations. */
    @Test
    void preparedImageUsesFullViewAcrossDeclaredSizeMatrix() throws Exception {
        byte[] table = tinyBtf();
        long[] declaredSizes = {
            0L,
            64L,
            64L + table.length - 1,
            64L + table.length + 8,
            64L + table.length * 2L + 32,
            Long.MIN_VALUE
        };
        for (long declaredSize : declaredSizes) {
            byte[] content = arm64ImageWithBtf(declaredSize, table);
            ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
            FactQuery.MemberOffset query =
                    FactQuery.memberOffset(
                            "foo",
                            List.of("bar"),
                            new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            PreparationOutcome prepOutcome =
                    KernelResources.prepare(TestSources.arm64Image(source));
            PreparedResources owner =
                    assertInstanceOf(
                                    PreparationOutcome.Ready.class,
                                    prepOutcome,
                                    preparationDetail(prepOutcome))
                            .resources();
            try (owner) {
                Arm64Image image =
                        owner.resources().stream()
                                .filter(Arm64Image.class::isInstance)
                                .map(Arm64Image.class::cast)
                                .findFirst()
                                .orElseThrow();
                CombinedFactReport prepared =
                        ((ExtractionOutcome.Completed<CombinedFactReport>)
                                        KernelExtractors.analyzer()
                                                .analyzePrepared(request, List.of(image)))
                                .report();
                ProviderFactReport direct =
                        ((ExtractionOutcome.Completed<ProviderFactReport>)
                                        KernelExtractors.btf().extract(request, image))
                                .report();
                assertEquals(content.length, image.size());
                assertFalse(
                        prepared.result(query).candidates().isEmpty(),
                        "prepared BTF scans the full Image view for declared size "
                                + Long.toUnsignedString(declaredSize));
                assertFalse(prepared.sources().isEmpty());
                assertEquals(SourceKind.ARM64_IMAGE, prepared.sources().get(0).sourceKind());
                assertFalse(
                        direct.result(query).candidates().isEmpty(),
                        "the explicitly selected prepared image is the same complete view");
                assertEquals(
                        direct.result(query).candidates().size(),
                        prepared.result(query).candidates().size());
            }
        }
    }

    /** Checks that a second BTF table is observed even beyond the legacy declared boundary. */
    @Test
    void preparedImageObservesSecondBtfWhenItCrossesLegacyDeclaredBoundary() throws Exception {
        byte[] table = tinyBtf();
        int secondOffset = 64 + table.length + 4;
        long declaredSize = secondOffset + table.length / 2L;
        byte[] content = new byte[secondOffset + table.length];
        ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN).putLong(16, declaredSize);
        content[56] = 'A';
        content[57] = 'R';
        content[58] = 'M';
        content[59] = 'd';
        System.arraycopy(table, 0, content, 64, table.length);
        System.arraycopy(table, 0, content, secondOffset, table.length);
        ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
        FactQuery.MemberOffset query =
                FactQuery.memberOffset(
                        "foo",
                        List.of("bar"),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        try (owner) {
            Arm64Image image =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            CombinedFactReport prepared =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.analyzer()
                                            .analyzePrepared(request, List.of(image)))
                            .report();
            assertEquals(FactState.VALUE, prepared.result(query).state());
            assertEquals(1, prepared.result(query).candidates().size());
            List<FactEvidence> preparedEvidence =
                    prepared.result(query).candidates().get(0).evidence();
            assertEquals(2, preparedEvidence.size());
            assertNotSame(preparedEvidence.get(0).source(), preparedEvidence.get(1).source());
            List<Long> preparedTableOffsets =
                    preparedEvidence.stream()
                            .map(
                                    evidence -> {
                                        EvidenceLocation.ViewAndLeaf location =
                                                assertInstanceOf(
                                                        EvidenceLocation.ViewAndLeaf.class,
                                                        evidence.location());
                                        ViewProvenance.SingleSourcePath path =
                                                assertInstanceOf(
                                                        ViewProvenance.SingleSourcePath.class,
                                                        location.provenance());
                                        return path.steps().stream()
                                                .filter(
                                                        step ->
                                                                step.operation()
                                                                        == ArtifactConversionOperation
                                                                                .IMAGE_BTF_SLICE)
                                                .mapToLong(step -> step.inputOffset().toBits())
                                                .findFirst()
                                                .orElseThrow();
                                    })
                            .sorted()
                            .toList();
            assertEquals(
                    List.of(64L, (long) secondOffset),
                    preparedTableOffsets,
                    "the second complete table is retained past the declared header size");
            ProviderFactReport direct =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.btf().extract(request, image))
                            .report();
            assertEquals(FactState.VALUE, direct.result(query).state());
            assertEquals(2, direct.sources().size());
            assertEquals(2, direct.result(query).candidates().get(0).evidence().size());
            assertEquals(
                    preparedTableOffsets,
                    direct.result(query).candidates().get(0).evidence().stream()
                            .map(
                                    evidence -> {
                                        EvidenceLocation.ViewAndLeaf location =
                                                assertInstanceOf(
                                                        EvidenceLocation.ViewAndLeaf.class,
                                                        evidence.location());
                                        ViewProvenance.SingleSourcePath path =
                                                assertInstanceOf(
                                                        ViewProvenance.SingleSourcePath.class,
                                                        location.provenance());
                                        return path.steps().stream()
                                                .filter(
                                                        step ->
                                                                step.operation()
                                                                        == ArtifactConversionOperation
                                                                                .IMAGE_BTF_SLICE)
                                                .mapToLong(step -> step.inputOffset().toBits())
                                                .findFirst()
                                                .orElseThrow();
                                    })
                            .sorted()
                            .toList());
        }
    }

    /** Checks planning of externally hidden queries and omission of unsupported calls. */
    @Test
    void externalHiddenQueriesArePlannedAndUnsupportedCallsAreNotInvoked() {
        FactQuery.TypeSize unsupportedQuery =
                FactQuery.typeSize("absent", new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger unsupportedCalls = new AtomicInteger();
        KernelEvidenceProvider<String> unsupported =
                new KernelEvidenceProvider<>() {
                    /** Identifies the external provider used for query planning. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports support for the candidate query and input. */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return false;
                    }

                    /** Returns the provider report for the query-planning case. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        unsupportedCalls.incrementAndGet();
                        throw new AssertionError(
                                "unsupported external provider must not be called");
                    }
                };
        var unsupportedOutcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(unsupportedQuery),
                                List.of(),
                                List.of(new ProviderCall<>(unsupported, "x")));
        CombinedFactReport unsupportedReport =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        unsupportedOutcome,
                                        outcomeDetail(unsupportedOutcome)))
                        .report();
        assertEquals(0, unsupportedCalls.get());
        assertEquals(
                "analysis.no_matching_query", unsupportedReport.attempts().get(0).reason().value());

        FactQuery.InitializedObject object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery<?> hidden =
                FactQuery.structLayout(
                        object.scope(),
                        "cred",
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<AnalysisRequest> seen = new AtomicReference<>();
        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /** Identifies a provider that does not support the planned query. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports whether the candidate query is supported. */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return candidate.equals(hidden);
                    }

                    /**
                     * Returns the provider outcome used to verify unsupported calls are skipped.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        calls.incrementAndGet();
                        seen.set(request);
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("source.unavailable"),
                                        new StableCode("source.test")));
                    }
                };
        ExtractionOutcome<CombinedFactReport> outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(object),
                                List.of(),
                                List.of(new ProviderCall<>(provider, "external")));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        outcomeDetail(outcome)))
                        .report();
        assertEquals(1, calls.get());
        assertEquals(List.of(hidden), seen.get().queries());
        assertEquals(List.of(object), report.request().queries());
        assertEquals(hidden, report.result(object).supportingFacts().get(0).query());
    }

    /** Checks that external providers run before a closed prepared owner is rejected. */
    @Test
    void externalRunsBeforeClosedPreparedOwnerIsRejected() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArrayList<String> events = new ArrayList<>();
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.systemMap(bytes(systemMap(), reads, events))))
                        .resources();
        SymbolText symbols =
                owner.resources().stream()
                        .filter(SymbolText.class::isInstance)
                        .map(SymbolText.class::cast)
                        .findFirst()
                        .orElseThrow();
        owner.close();
        int afterPrepare = reads.get();
        events.clear();
        FactQuery.SymbolLookup query =
                FactQuery.symbol(
                        "_text",
                        AddressSpace.STATIC_VIRTUAL,
                        new VerificationPolicy.RequireIndependentFamilies(1));
        KernelEvidenceProvider<String> external =
                new KernelEvidenceProvider<>() {
                    /** Identifies the external provider for the closed-owner ordering case. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.SYMBOL;
                    }

                    /** Reports support for the candidate query. */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return candidate == query;
                    }

                    /** Returns a report from the external provider. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        events.add("external");
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("source.unavailable"),
                                        new StableCode("source.test")));
                    }
                };
        var outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(query),
                                List.of(symbols),
                                List.of(new ProviderCall<>(external, "external")));
        var rejected = assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertEquals(List.of("external"), events);
        assertEquals(afterPrepare, reads.get());
    }

    /** Checks that producer identity mismatch fails before prepared-owner admission. */
    @Test
    void externalProducerMismatchFailsBeforePreparedOwnerAdmission() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source = bytes(systemMap(), reads, new ArrayList<>());
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(TestSources.systemMap(source)))
                        .resources();
        try (owner) {
            SymbolText symbols =
                    owner.resources().stream()
                            .filter(SymbolText.class::isInstance)
                            .map(SymbolText.class::cast)
                            .findFirst()
                            .orElseThrow();
            int readsAfterPrepare = reads.get();
            FactQuery.SymbolLookup query =
                    FactQuery.symbol(
                            "_text",
                            AddressSpace.STATIC_VIRTUAL,
                            new VerificationPolicy.RequireIndependentFamilies(1));
            AnalysisRequest request = AnalysisRequest.of(query);
            ExtractorBuildIdentity wrongProducer =
                    new ExtractorBuildIdentity(
                            DistributionKind.RELEASE,
                            "io.github.other:kernel-symbol-extractor",
                            "0.0.0",
                            "wrong",
                            SourceTreeState.CLEAN);
            KernelEvidenceProvider<String> external =
                    new KernelEvidenceProvider<>() {
                        /** Identifies the provider with a mismatched producer identity. */
                        @Override
                        public ProviderKind kind() {
                            return ProviderKind.SYMBOL;
                        }

                        /** Reports support for the candidate query. */
                        @Override
                        public boolean supports(FactQuery<?> candidate, String input) {
                            return candidate == query;
                        }

                        /** Returns a report carrying the submitted producer identity. */
                        @Override
                        public ExtractionOutcome<ProviderFactReport> extract(
                                AnalysisRequest submitted, String input) {
                            ProviderFactReport report =
                                    io.github.nickji2019.kernelsymbolextractor.api
                                            .EngineFactReportFixtures.report(
                                            submitted,
                                            wrongProducer,
                                            ProviderKind.SYMBOL,
                                            SourceKind.SYSTEM_MAP,
                                            DetectedFormat.SYMBOL_TEXT,
                                            candidate -> null);
                            return new ExtractionOutcome.Completed<>(report);
                        }
                    };
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(symbols),
                                    List.of(new ProviderCall<>(external, "external")));
            var failed =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class, outcome, outcomeDetail(outcome));
            assertEquals(FailureStage.RECONCILIATION, failed.stage());
            assertEquals("analysis.failed", failed.failure().code().value());
            assertEquals("analysis.report_invalid", failed.failure().detailCode().value());
            assertEquals(readsAfterPrepare, reads.get());
        }
    }

    /** Checks BTF access across the complete image view when declared image size is zero. */
    @Test
    void preparedImageBtfUsesCompleteViewWhenDeclaredSizeIsZero() throws Exception {
        byte[] content = arm64ImageWithTrailingBtf();
        ArtifactSource source = bytes(content, new AtomicInteger(), new ArrayList<>());
        FactQuery.MemberOffset query =
                FactQuery.memberOffset(
                        "foo",
                        List.of("bar"),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        PreparationOutcome prepOutcome = KernelResources.prepare(TestSources.arm64Image(source));
        PreparedResources owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                prepOutcome,
                                preparationDetail(prepOutcome))
                        .resources();
        try (owner) {
            Arm64Image image =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            assertEquals(0L, image.declaredImageSize().toBits());
            assertEquals(content.length, image.size());
            CombinedFactReport prepared =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.analyzer()
                                            .analyzePrepared(request, List.of(image)))
                            .report();
            assertFalse(prepared.result(query).candidates().isEmpty());
            assertEquals(SourceKind.ARM64_IMAGE, prepared.sources().get(0).sourceKind());
            ProviderFactReport direct =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.btf().extract(request, image))
                            .report();
            assertFalse(direct.result(query).candidates().isEmpty());
            assertEquals(
                    direct.result(query).candidates().size(),
                    prepared.result(query).candidates().size());
        }
    }

    @Test
    void replacingOwnedSymbolReadSkipsDefaultImageDiscovery() {
        var calls = new AtomicInteger();
        var bytes = tinyImageWithKallsyms();
        var ranges = new ArrayList<String>();
        var source = TestSources.arm64Image(() -> new ArtifactSource.ReadLease() {
            public long size() { return bytes.length; }
            public ByteBuffer readFully(long offset, int length) {
                ranges.add(offset + "+" + length);
                return ByteBuffer.wrap(bytes, Math.toIntExact(offset), length).slice();
            }
            public void close() {}
        });
        var query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL);
        var defaults = KernelExtractors.preparedBindings();
        var operations = defaults.operations().stream().map(op ->
                op.provider().kind() == ProviderKind.SYMBOL
                        ? new AnalysisBindings.Operation(op.provider(), op.views(), true,
                                (request, resource, borrow) -> {
                                    calls.incrementAndGet();
                                    assertInstanceOf(Arm64Image.class, resource);
                                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                                }) : op).toList();
        var bindings = new AnalysisBindings(operations, defaults.staticData(), defaults.staticRead(),
                defaults.treeRead(), defaults.physicalRead(), defaults.codeRead());
        var invocation = OwnedExtraction.snapshot(List.of(source), ExtractionOptions.defaults(), query);
        assertThrows(KernelExtractionCancelledException.class, () ->
                invocation.execution().runSync(() -> invocation.run(
                        new CodeRuleSet(List.of()), bindings, getClass().getClassLoader(),
                        EngineBridge::prepareSelected)));
        assertEquals(1, calls.get());
        // Root format and payload format each inspect the same header. No symbol payload read.
        assertEquals(List.of("0+64", "0+64"), ranges);
    }

    @Test
    void sameKindBindingOwnsBorrowedReportAndStream() throws Exception {
        var reads = new AtomicInteger();
        var source = TestSources.rawBtf(bytes(tinyFooBtf(), reads, new ArrayList<>()), BtfTarget.AARCH64_LE);
        var query = FactQuery.typeSize("int");
        var request = AnalysisRequest.of(query);
        var value = new FactValue.OffsetValue(UInt64.fromBits(73), OffsetBase.TYPE_SIZE);
        try (var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(source)).resources()) {
            var table = owner.resources().get(0);
            int preparedReads = reads.get();
            var raw = new ProviderReport(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                    new StableCode("provider.completed"),
                    BuildIdentityProvider.INSTANCE.current(getClass().getClassLoader()), List.of(),
                    List.of(new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                            SourceState.READY, UInt64.fromBits(table.size()), new StableCode("source.ready"),
                            table.origin().steps(), List.of(new ProviderObservation.Candidate(
                                    AnalysisRequestAdapter.legacyHandle(0),
                                    AnalysisRequestAdapter.toLegacy(request).facts().get(0).probes().get(0),
                                    value, new EvidenceLocation.ArtifactByteRange(
                                            UInt64.fromBits(24), UInt64.fromBits(12)), List.of())), List.of())));
            class Replacement implements KernelStreamingProvider<KernelResource> {
                int reports;
                int streams;

                public ProviderKind kind() { return ProviderKind.BTF; }

                public boolean supports(FactQuery<?> fact, KernelResource input) {
                    return fact.equals(query) && input instanceof BtfTable;
                }

                public ExtractionOutcome<ProviderReport> borrowed(
                        AnalysisRequest selected, KernelResource input, PreparedResourcesAccess.CallBorrow borrow) {
                    assertEquals(request, selected);
                    assertSame(source, input.origin().root());
                    assertEquals(table.size(), borrow.rootSourceSize(input));
                    reports++;
                    return new ExtractionOutcome.Completed<>(raw);
                }

                public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest selected, KernelResource input) {
                    return ProviderProjection.direct(selected, new ExtractionOutcome.Completed<>(raw), null, input);
                }

                public ExtractionOutcome<AnalysisSummary> scan(
                        AnalysisRequest selected, KernelResource input, KernelRecordSink sink) {
                    streams++;
                    return RecordScan.emitReport(selected, new ProviderCall<>(this, input),
                            new RecordProtocolSink(selected, sink));
                }
            }
            var replacement = new Replacement();
            var defaults = KernelExtractors.preparedBindings();
            var operations = defaults.operations().stream().map(op ->
                    op.provider().kind() == ProviderKind.BTF
                            ? new AnalysisBindings.Operation(replacement, op.views(),
                                    op.deduplicateViews(), replacement::borrowed) : op).toList();
            var bindings = new AnalysisBindings(operations, defaults.staticData(), defaults.staticRead(),
                    defaults.treeRead(), defaults.physicalRead(), defaults.codeRead());
            var analyzer = new KernelAnalyzer(new CodeRuleSet(List.of()), bindings);
            var result = completedLookup(analyzer.analyzePrepared(request, List.of(table, table)));
            assertEquals(2, replacement.reports);
            assertEquals(value, result.result(query).candidates().get(0).value());
            var bound = bindings.operations().stream().filter(op -> op.provider().kind() == ProviderKind.BTF)
                    .findFirst().orElseThrow();
            var records = new ArrayList<KernelRecord>();
            var call = new ProviderCall<>(bound.provider(), table);
            var summary = completedLookup(KernelExtractors.scan(request, call, records::add));
            assertEquals(1, replacement.streams);
            assertEquals(records.size(), summary.emittedRecordCount());
            assertEquals(List.of(value), records.stream().filter(KernelRecord.ScalarCandidate.class::isInstance)
                    .map(KernelRecord.ScalarCandidate.class::cast).map(KernelRecord.ScalarCandidate::value).toList());
            assertInstanceOf(KernelRecord.FactEnd.Value.class, records.get(records.size() - 1));
            var delivered = new AtomicInteger();
            var stopped = KernelExtractors.scan(request, call, record -> {
                delivered.incrementAndGet();
                throw new java.io.IOException("stop");
            });
            var failure = assertInstanceOf(ExtractionOutcome.Failed.class, stopped);
            assertEquals("scan.sink_failed", failure.failure().detailCode().value());
            assertEquals(1, delivered.get());
            assertEquals(2, replacement.streams);
            assertEquals(preparedReads, reads.get(), "the original BTF reader must not run");

            var invocation = OwnedExtraction.snapshot(List.of(source), ExtractionOptions.defaults(), query);
            var owned = invocation.execution().runSync(() -> invocation.run(
                    new CodeRuleSet(List.of()), bindings, getClass().getClassLoader(),
                    EngineBridge::prepareSelected));
            assertEquals(3, replacement.reports);
            assertEquals(value, owned.result(query).candidates().get(0).value());
        }
    }

    /** Only full-image discovery reads the entire view. Table payload reads stay independent. */
    private static final class ImageReads implements ArtifactSource {
        final byte[] bytes;
        final int tableLength = tinyBtf().length;
        final AtomicInteger discoveries = new AtomicInteger();
        final AtomicInteger tables = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        java.util.concurrent.CountDownLatch parallelGate;
        boolean active;
        boolean interrupt;
        boolean fail;

        ImageReads(byte[]... parts) {
            bytes = arm64ImageWithBtf(0, parts);
        }

        public ReadLease openRead() {
            return new ReadLease() {
                public long size() { return bytes.length; }

                public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                    if (active) {
                        reads.incrementAndGet();
                        if (offset == 0 && length == bytes.length) {
                            discoveries.incrementAndGet();
                            if (parallelGate != null) {
                                parallelGate.countDown();
                                ExtractionTaskTest.waitFor(parallelGate);
                            }
                            if (interrupt) Thread.currentThread().interrupt();
                            if (fail) throw new java.io.IOException("discovery");
                        }
                        if (offset >= 64 && length == tableLength) tables.incrementAndGet();
                    }
                    return ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer();
                }

                public void close() {}
            };
        }

        PreparedResources prepare() {
            var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                    KernelResources.prepare(TestSources.arm64Image(this))).resources();
            active = true;
            return owner;
        }
    }

    @Test
    void repeatedImageReusesOnlyDiscoveryAndPreservesConflictingOccurrences() throws Exception {
        var first = new ImageReads(tinyBtf(16), new byte[3], tinyBtf(32));
        var second = new ImageReads(new byte[128]);
        var query = FactQuery.memberOffset("foo", "bar");
        var request = AnalysisRequest.of(query);
        var strict = FactQuery.memberOffset("foo", "bar",
                new VerificationPolicy.RequireIndependentFamilies(2));
        try (var owner = first.prepare(); var empty = second.prepare()) {
            var a = owner.resources().get(0);
            var b = empty.resources().get(0);
            var analyzer = KernelExtractors.analyzer();
            var result = completedLookup(analyzer.analyzePrepared(request, List.of(a, b, a, b)));
            assertEquals(1, first.discoveries.get());
            assertEquals(1, second.discoveries.get());
            assertEquals(4, first.tables.get());
            assertEquals(4, result.attempts().size());
            assertEquals(List.of(SourceState.READY, SourceState.READY, SourceState.BTF_ABSENT,
                            SourceState.READY, SourceState.READY, SourceState.BTF_ABSENT),
                    result.sources().stream().map(SourceAttempt::state).toList());
            assertEquals(FactState.CONFLICT, result.result(query).state());
            assertEquals(2, result.result(query).candidates().size());
            assertEquals(2, result.result(query).candidates().get(0).evidence().size());
            completedLookup(analyzer.analyzePrepared(request, List.of(a, b)));
            assertEquals(2, first.discoveries.get());
            assertEquals(2, second.discoveries.get());
            var strictResult = completedLookup(analyzer.analyzePrepared(
                    AnalysisRequest.of(strict), List.of(a, a)));
            assertEquals(3, first.discoveries.get());
            assertEquals(2, strictResult.result(strict).candidates().size());
            for (var candidate : strictResult.result(strict).candidates()) {
                assertEquals(2, candidate.evidence().size());
                assertFalse(candidate.policySatisfied());
            }
            int before = first.reads.get();
            var symbols = AnalysisRequest.of(FactQuery.symbol("_text", AddressSpace.TEXT_RELATIVE));
            completedLookup(analyzer.analyzePrepared(symbols, List.of(a, a)));
            assertEquals(before, first.reads.get());
        }
    }

    @Test
    void repeatedImageDoesNotPublishReadFailureOrCancellationAsAbsence() throws Exception {
        var source = new ImageReads(tinyBtf());
        var query = FactQuery.typeSize("int");
        var request = AnalysisRequest.of(query);
        try (var owner = source.prepare()) {
            var image = owner.resources().get(0);
            var twice = List.of(image, image);
            var analyzer = KernelExtractors.analyzer();
            source.fail = true;
            var failed = completedLookup(analyzer.analyzePrepared(request, twice));
            assertEquals(List.of(SourceState.READ_FAILED, SourceState.READ_FAILED),
                    failed.sources().stream().map(SourceAttempt::state).toList());
            assertEquals(1, source.discoveries.get());
            source.interrupt = true;
            try {
                assertInstanceOf(ExtractionOutcome.Cancelled.class, analyzer.analyzePrepared(request, twice));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(2, source.discoveries.get());
            source.interrupt = false;
            source.fail = false;
            var success = completedLookup(analyzer.analyzePrepared(request, twice));
            assertEquals(FactState.VALUE, success.result(query).state());
            assertEquals(3, source.discoveries.get());
        }
    }


    @Test
    void repeatedImageKeepsDamageBesideEachIndependentTableRead() throws Exception {
        byte[] damaged = tinyBtf();
        ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 0);
        var source = new ImageReads(tinyBtf(), new byte[3], damaged);
        var query = FactQuery.typeSize("int");
        try (var owner = source.prepare()) {
            var view = owner.resources().get(0);
            var result = completedLookup(KernelExtractors.analyzer().analyzePrepared(
                    AnalysisRequest.of(query), List.of(view, view)));
            assertEquals(1, source.discoveries.get());
            assertEquals(2, source.tables.get());
            assertEquals(List.of(SourceState.READY, SourceState.PARTIAL,
                            SourceState.READY, SourceState.PARTIAL),
                    result.sources().stream().map(SourceAttempt::state).toList());
            assertEquals(1, result.result(query).candidates().size());
            assertEquals(2, result.result(query).candidates().get(0).evidence().size());
        }
    }

    @Test
    void parallelImageWorkersKeepIndependentDiscoveries() {
        var first = new ImageReads(tinyBtf(16));
        var second = new ImageReads(tinyBtf(32));
        var gate = new java.util.concurrent.CountDownLatch(2);
        first.parallelGate = second.parallelGate = gate;
        first.active = second.active = true;
        var a = TestSources.arm64Image(first);
        var b = TestSources.arm64Image(second);
        var query = FactQuery.memberOffset("foo", "bar");
        var result = KernelExtractors.extract(List.of(a, b, a), new ExtractionOptions(2), query);
        assertEquals(FactState.CONFLICT, result.result(query).state());
        assertEquals(2, result.sources().size());
        assertEquals(1, first.discoveries.get());
        assertEquals(1, second.discoveries.get());
    }

}
