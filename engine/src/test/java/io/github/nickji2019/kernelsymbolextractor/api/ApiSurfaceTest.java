package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Modifier;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class ApiSurfaceTest {
    private static final String API = "io.github.nickji2019.kernelsymbolextractor.api.";

    @Test void providerContractIsBlockingAndReturnsTheSingleFinalReportType() {
        assertEquals(Set.of("kind", "supports", "extract"), java.util.Arrays.stream(
                KernelEvidenceProvider.class.getDeclaredMethods()).map(method -> method.getName())
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors().length);
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors()[0].getParameterCount());
        assertTrue(FactReport.class.isSealed());
        assertEquals(Set.of(ProviderFactReport.class, CombinedFactReport.class),
                Set.of(FactReport.class.getPermittedSubclasses()));
    }

    @Test void preparedAnalyzerHasDistinctListErasureSafeBlockingEntrypoints() throws Exception {
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, java.util.Map.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, java.util.Map.class, java.util.Map.class, List.class).getReturnType());
        assertFalse(java.util.Arrays.stream(KernelAnalyzer.class.getMethods()).anyMatch(method ->
                method.getName().equals("analyze")));
    }

    @Test void removedReportTypesAndStringFactLookupStayAbsent() throws NoSuchMethodException {
        for (String name : List.of("RecognitionReport", "CandidateProjection", "CandidateResult",
                "MergedReport", "ProviderCallSummary", "CandidateFactReport", "FactLookup",
                "ExtractionReport", "ProviderExtractionReport", "KernelReport", "ProviderReportQueries",
                "DerivedFactResult", "LegacyKernelEvidenceProvider", "LegacyEvidenceBridge",
                "ProviderFactReportBridge", "FactReportProjection", "MergeProjectionBridge"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(API + name));

        for (var method : FactReport.class.getMethods())
            assertFalse(method.getName().equals("fact") && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == String.class);
        assertEquals(1, FactReport.class.getMethod("result", FactQuery.class).getParameterCount());
    }

    @Test void resultApiHasNoSettersOrAndroidImplementationTypes() {
        for (Class<?> type : List.of(FactReport.class, ProviderFactReport.class, CombinedFactReport.class,
                FactEntry.class, FactResult.class, ValueCandidate.class, CandidateEvidence.class,
                ProviderAttempt.class, SourceAttempt.class, FactAttempt.class, ViewProvenance.class,
                EvidenceLocation.class, SupportingFact.class, KernelRecord.class, ProviderReport.class,
                SourceReport.class, CodeMemberRelationQuery.class, CodeSymbolBinding.class,
                CodeFunctionWindow.class, CodeMemberRelationReport.class, CodeMemberRelationResult.class,
                CodeMemberRelationCandidate.class, CodeNumericProof.class, CodeAccessObservation.class,
                CodeRelationDiagnostic.class, CodeCallArgumentQuery.class, CodeCallSymbolBinding.class,
                CodeCallFunctionWindow.class, CodeCallArgumentCandidate.class, CodeCallArgumentSite.class,
                CodeCallArgumentReport.class, CodeCallArgumentDiagnostic.class)) {
            for (var field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) assertTrue(Modifier.isFinal(field.getModifiers()),
                        type.getName() + "." + field.getName());
            }
            for (var method : type.getDeclaredMethods()) {
                assertFalse(Modifier.isPublic(method.getModifiers()) && method.getName().startsWith("set"),
                        type.getName() + "." + method.getName());
                String returnType = method.getReturnType().getName();
                assertFalse(returnType.startsWith("android.") || returnType.startsWith("kotlin.")
                        || returnType.toLowerCase(java.util.Locale.ROOT).contains("capstone"), returnType);
            }
        }
    }

    @Test void codeRelationApiTypesAreJavaOnlyAndUseTheFrozenVerificationChannel() {
        assertEquals("CODE_INFERRED", CodeRelationVerification.CODE_INFERRED.name());
        assertEquals(15, CodeMemberRelationId.values().length);
        for (Class<?> type : List.of(CodeMemberRelationQuery.class, CodeSymbolBinding.class,
                CodeFunctionWindow.class, CodeMemberRelationReport.class,
                CodeMemberRelationResult.class, CodeMemberRelationCandidate.class,
                CodeNumericProof.class, CodeAccessObservation.class, CodeRelationDiagnostic.class)) {
            assertTrue(type.isRecord(), type.getName());
            for (var method : type.getDeclaredMethods()) {
                String returnType = method.getReturnType().getName();
                assertFalse(returnType.startsWith("android.") || returnType.startsWith("kotlin.")
                        || returnType.toLowerCase(java.util.Locale.ROOT).contains("capstone"), returnType);
            }
        }
    }

    @Test void finalFactReportReachableGraphContainsNoOrdinalReferenceOrLegacyAdapter() {
        ApiGraphAssertions.assertNoOrdinalMembers(Set.of(FactReport.class, ProviderFactReport.class,
                CombinedFactReport.class, FactEntry.class, FactResult.class, ValueCandidate.class,
                CandidateEvidence.class, FactAttempt.class, ProviderAttempt.class, SourceAttempt.class,
                ViewProvenance.class, EvidenceLocation.class, SupportObservation.class,
                SupportingFact.class), Set.of(KernelRecord.class));
    }

    @Test void elfViewsAreClosedResourcesAndDoNotExposeCompanionBuilders() {
        assertArrayEquals(new Class<?>[] { Arm64Image.class, BtfTable.class, SymbolText.class,
                ElfSymbolTable.class, ElfCodeRegion.class, ElfDataRegion.class, FdtBlob.class },
                KernelResource.class.getPermittedSubclasses());
        for (Class<?> type : List.of(ElfSymbolTable.class, ElfCodeRegion.class, ElfDataRegion.class)) {
            assertTrue(Modifier.isFinal(type.getModifiers()));
            assertEquals(0, type.getConstructors().length);
            assertTrue(java.util.Arrays.stream(type.getDeclaredMethods()).noneMatch(method ->
                    method.getName().equals("addResource") || method.getName().equals("createResource")));
        }
        for (String factory : List.of("elfVmlinux", "rawFdt", "vendorBoot", "dtbo", "elfWithDeviceTrees"))
            assertTrue(java.util.Arrays.stream(KernelSource.class.getMethods()).anyMatch(method ->
                    method.getName().equals(factory) && java.util.Arrays.equals(method.getParameterTypes(),
                            new Class<?>[] { ArtifactSource.class })), factory);
    }

    @Test void directBtfFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("btf");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelStreamingProvider.class, provider.getReturnType());
        assertArrayEquals(new java.lang.reflect.Type[] { KernelResource.class }, generic.getActualTypeArguments());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(method -> method.getName().equals("legacyBtf")));
        assertFalse(java.util.Arrays.stream(KernelScan.class.getMethods())
                .anyMatch(method -> method.getName().equals("scanPreparedBtf")));
        var many = KernelExtractors.class.getMethod("extractBtf", AnalysisRequest.class, List.class);
        var list = (java.lang.reflect.ParameterizedType) many.getGenericParameterTypes()[1];
        assertEquals(BtfTable.class, list.getActualTypeArguments()[0]);
    }

    @Test void compositeBtfApiHasOnlyTheReviewedFragmentFactoryShape() throws Exception {
        assertTrue(BtfTable.Fragment.class.isRecord());
        assertArrayEquals(new Class<?>[] { KernelResource.class, long.class, long.class, long.class },
                java.util.Arrays.stream(BtfTable.Fragment.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getType).toArray(Class<?>[]::new));
        assertEquals(BtfTable.class, BtfTable.class.getMethod("compose", BtfTarget.class,
                Endianness.class, long.class, List.class).getReturnType());
    }

    @Test void compositeBtfPublicReadSplitsAcrossOwnersAndNeverReadsAcrossGap() throws Exception {
        String fixturePath = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR");
        assumeTrue(fixturePath != null && Files.isDirectory(Path.of(fixturePath)),
                "external BTF-MULTI fixture directory is not configured");
        Path fixtureDir = Path.of(fixturePath);
        byte[] tableBytes = Files.readAllBytes(fixtureDir.resolve("synthetic-complete-one-table.btf"));
        byte[] splitFirst = Files.readAllBytes(fixtureDir.resolve("split-fragment-0.bin"));
        byte[] splitSecond = Files.readAllBytes(fixtureDir.resolve("split-fragment-1.bin"));
        byte[] gapFirst = Files.readAllBytes(fixtureDir.resolve("gap-fragment-0.bin"));
        byte[] gapSecond = Files.readAllBytes(fixtureDir.resolve("gap-fragment-1.bin"));
        assertEquals(82, tableBytes.length);
        assertArrayEquals(Arrays.copyOfRange(tableBytes, 0, 19), splitFirst);
        assertArrayEquals(Arrays.copyOfRange(tableBytes, 19, 82), splitSecond);
        assertArrayEquals(splitFirst, gapFirst);
        assertArrayEquals(splitSecond, gapSecond);
        byte[] firstBytes = tableBytes.clone();
        byte[] secondBytes = tableBytes.clone();
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        PreparedOwner first = preparedImage(firstBytes, firstReads);
        PreparedOwner second = preparedImage(secondBytes, secondReads);
        try (PreparedResources firstOwner = first.owner(); PreparedResources secondOwner = second.owner()) {
            BtfTable split = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 82,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 19),
                            new BtfTable.Fragment(second.image(), 19, 19, 63)));
            assertThrows(IllegalStateException.class, split::owner);
            assertThrows(IllegalStateException.class, split::sourceOffset);
            assertEquals(82, split.size());
            assertArrayEquals(tableBytes, bytes(split.readFully(0, 82)));
            assertEquals(1, firstReads.get());
            assertEquals(1, secondReads.get());

            BtfTable sameOwner = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 82,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 19),
                            new BtfTable.Fragment(first.image(), 19, 19, 63)));
            assertArrayEquals(tableBytes, bytes(sameOwner.readFully(0, 82)));

            BtfTable gapped = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 83,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 19),
                            new BtfTable.Fragment(second.image(), 19, 20, 63)));
            int readsBeforeGap = firstReads.get() + secondReads.get();
            assertThrows(IllegalArgumentException.class, () -> gapped.readFully(18, 3));
            assertEquals(readsBeforeGap, firstReads.get() + secondReads.get());
            assertThrows(IllegalArgumentException.class, () -> gapped.readFully(19, 1));
            assertArrayEquals(splitSecond,
                    bytes(gapped.readFully(20, 63)));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 8,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 4),
                            new BtfTable.Fragment(first.image(), 2, 4, 4))));
        }
    }

    @Test void compositeAdmissionFailureRollsBackBeforeAnyLeafRead() throws Exception {
        byte[] firstBytes = new byte[82];
        byte[] middleBytes = new byte[82];
        byte[] secondBytes = new byte[82];
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger middleReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        PreparedOwner first = preparedImage(firstBytes, firstReads);
        PreparedOwner middle = preparedImage(middleBytes, middleReads);
        PreparedOwner second = preparedImage(secondBytes, secondReads);
        second.owner().close();
        try (PreparedResources firstOwner = first.owner(); PreparedResources middleOwner = middle.owner();
                PreparedResources secondOwner = second.owner()) {
            BtfTable split = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 3,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 1),
                            new BtfTable.Fragment(middle.image(), 0, 1, 1),
                            new BtfTable.Fragment(second.image(), 0, 2, 1)));
            ArrayList<PreparedResources> rollbackOrder = new ArrayList<>();
            assertThrows(IllegalStateException.class, () -> PreparedResourcesAccess
                    .borrowWithReleaseObserver(List.of(split), rollbackOrder::add));
            assertEquals(0, firstReads.get());
            assertEquals(0, middleReads.get());
            assertEquals(0, secondReads.get());
            assertEquals(List.of(middleOwner, firstOwner), rollbackOrder);
        }
    }

    @Test void compositeBorrowUsesLogicalOwnerOrderAndClosesInReverse() throws Exception {
        byte[] data = new byte[16];
        PreparedOwner first = preparedImage(data, new AtomicInteger());
        PreparedOwner second = preparedImage(data, new AtomicInteger());
        try (PreparedResources firstOwner = first.owner(); PreparedResources secondOwner = second.owner()) {
            BtfTable composite = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 2,
                    List.of(new BtfTable.Fragment(second.image(), 0, 0, 1),
                            new BtfTable.Fragment(first.image(), 0, 1, 1)));
            ArrayList<PreparedResources> releaseOrder = new ArrayList<>();
            PreparedResourcesAccess.CallBorrow borrow = PreparedResourcesAccess
                    .borrowWithReleaseObserver(List.of(composite), releaseOrder::add);
            borrow.close();
            assertEquals(List.of(firstOwner, secondOwner), releaseOrder,
                    "normal teardown releases owners in reverse admission order");
            assertThrows(IllegalStateException.class, () -> borrow.readFully(composite, 0, 1));
            firstOwner.close();
            secondOwner.close();
        }
    }

    @Test void compositeFactoryRejectsInvalidRangesOrderingAndNestedTables() throws Exception {
        byte[] data = new byte[16];
        PreparedOwner prepared = preparedImage(data, new AtomicInteger());
        try (PreparedResources owner = prepared.owner()) {
            Arm64Image image = prepared.image();
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(image, 0, 0, 0))));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(image, 16, 0, 1))));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(image, 0, 15, 2))));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(image, 0, 4, 2),
                            new BtfTable.Fragment(image, 2, 0, 2))));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(image, 0, 0, 4),
                            new BtfTable.Fragment(image, 2, 4, 4))));
            BtfTable leaf = PreparedResourcesAccess.addBtfTable(owner, testOrigin(16), 16,
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 0);
            BtfTable nested = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 1,
                    List.of(new BtfTable.Fragment(image, 0, 0, 1)));
            assertThrows(IllegalArgumentException.class, () -> BtfTable.compose(
                    BtfTarget.AARCH64_LE, Endianness.LITTLE, 16,
                    List.of(new BtfTable.Fragment(nested, 0, 0, 1))));
            assertEquals(16, leaf.size());
        }
    }

    @Test void compositeBorrowAdmitsAllOwnersBeforeTheFirstRead() throws Exception {
        byte[] data = new byte[16];
        AtomicInteger firstReads = new AtomicInteger();
        AtomicInteger secondReads = new AtomicInteger();
        AtomicReference<PreparedResources> laterOwner = new AtomicReference<>();
        AtomicReference<Throwable> closeFailure = new AtomicReference<>();
        AtomicReference<Thread> closeThread = new AtomicReference<>();
        PreparedOwner first = preparedImage(data, firstReads, () -> {
            Thread closer = new Thread(() -> {
                try { laterOwner.get().close(); }
                catch (Throwable failure) { closeFailure.set(failure); }
            }, "composite-owner-close-probe");
            closeThread.set(closer);
            closer.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            while (closeThread.get().getState() != Thread.State.WAITING &&
                    closeThread.get().getState() != Thread.State.TERMINATED &&
                    System.nanoTime() < deadline) Thread.yield();
            assertEquals(Thread.State.WAITING, closeThread.get().getState(),
                    "every distinct owner must be admitted before the first source read");
        });
        PreparedOwner second = preparedImage(data, secondReads);
        laterOwner.set(second.owner());
        try (PreparedResources firstOwner = first.owner(); PreparedResources secondOwner = second.owner()) {
            BtfTable split = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 2,
                    List.of(new BtfTable.Fragment(first.image(), 0, 0, 1),
                            new BtfTable.Fragment(second.image(), 0, 1, 1)));
            assertEquals(2, split.readFully(0, 2).size());
            closeThread.get().join(1000);
            assertFalse(closeThread.get().isAlive());
            assertNull(closeFailure.get());
            assertEquals(1, firstReads.get());
            assertEquals(1, secondReads.get());
        }
    }

    @Test void compositePublicReadPreservesOrdinarySourceFailureCodes() throws Exception {
        for (PreparedResourcesAccess.ReadFaultKind kind : List.of(
                PreparedResourcesAccess.ReadFaultKind.READ,
                PreparedResourcesAccess.ReadFaultKind.DENIED,
                PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT)) {
            PreparedResources owner = PreparedResourcesAccess.create(List.of(), 16,
                    (offset, length) -> { throw new UncheckedIOException(
                            new PreparedResourcesAccess.ReadFault(kind, new IOException("synthetic"))); },
                    List.of());
            ResourceOrigin origin = testOrigin(16);
            Arm64Image image = PreparedResourcesAccess.addArm64Image(owner, origin, 16,
                    UInt64.fromBits(16), Endianness.LITTLE, 0);
            BtfTable composite = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE, 2,
                    List.of(new BtfTable.Fragment(image, 0, 0, 1),
                            new BtfTable.Fragment(image, 2, 1, 1)));
            try (owner) {
                IOException failure = assertThrows(IOException.class, () -> composite.readFully(0, 1));
                assertEquals(switch (kind) {
                    case READ -> "resource.read_failed";
                    case DENIED -> "input.denied";
                    case SOURCE_CONTRACT -> "input.source_contract";
                    case RESOURCE -> "resource.scratch_failed";
                    case CANCELLED -> "resource.read_failed";
                }, failure.getMessage());
            }
        }

        for (boolean returnNull : List.of(true, false)) {
            int requestedLength = returnNull ? 1 : 2;
            PreparedResources owner = PreparedResourcesAccess.create(List.of(), 16,
                    (offset, length) -> returnNull ? null : ByteChunk.copyOf(ByteBuffer
                            .wrap(new byte[] { 1 }).asReadOnlyBuffer()), List.of());
            Arm64Image image = PreparedResourcesAccess.addArm64Image(owner, testOrigin(16), 16,
                    UInt64.fromBits(16), Endianness.LITTLE, 0);
            BtfTable composite = BtfTable.compose(BtfTarget.AARCH64_LE, Endianness.LITTLE,
                    requestedLength, List.of(new BtfTable.Fragment(image, 0, 0, requestedLength)));
            try (owner) {
                IOException failure = assertThrows(IOException.class,
                        () -> composite.readFully(0, requestedLength));
                assertEquals("input.source_contract", failure.getMessage());
            }
        }
    }

    private record PreparedOwner(PreparedResources owner, Arm64Image image) {}

    private static PreparedOwner preparedImage(byte[] data, AtomicInteger reads) {
        return preparedImage(data, reads, () -> {});
    }

    private static PreparedOwner preparedImage(byte[] data, AtomicInteger reads, Runnable beforeRead) {
        PreparedResources owner = PreparedResourcesAccess.create(List.of(), data.length,
                (offset, length) -> {
                    reads.incrementAndGet();
                    beforeRead.run();
                    return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                            .slice().asReadOnlyBuffer());
                }, List.of());
        return new PreparedOwner(owner, PreparedResourcesAccess.addArm64Image(owner, testOrigin(data.length),
                data.length, UInt64.fromBits(data.length), Endianness.LITTLE, 0));
    }

    private static ResourceOrigin testOrigin(long size) {
        ArtifactSource source = () -> { throw new IOException("test origin is not opened"); };
        return new ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(0), UInt64.fromBits(size), List.of(), List.of());
    }

    private static byte[] bytes(ByteChunk chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    @Test void directSymbolFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("symbols");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelEvidenceProvider.class, provider.getReturnType());
        assertArrayEquals(new java.lang.reflect.Type[] { KernelResource.class }, generic.getActualTypeArguments());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(method -> method.getName().equals("legacySymbols")));
        var scan = KernelExtractors.class.getMethod("scanSymbols", KernelResource.class,
                SymbolSelection.class, KernelRecordSink.class);
        assertEquals(KernelResource.class, scan.getParameterTypes()[0]);
        assertFalse(java.util.Arrays.stream(KernelScan.class.getMethods())
                .anyMatch(method -> method.getName().equals("scanLegacySymbols")));
    }

    @Test void directStaticDataFacadeUsesPreparedImageAndTypedDependencies() throws Exception {
        var method = KernelExtractors.class.getMethod("extractStaticData", AnalysisRequest.class,
                Arm64Image.class, FactReport.class, UInt64.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
        assertArrayEquals(new Class<?>[] { AnalysisRequest.class, Arm64Image.class, FactReport.class,
                UInt64.class }, method.getParameterTypes());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(candidate -> candidate.getName().equals("extractStaticData")
                        && java.util.Arrays.equals(candidate.getParameterTypes(),
                                new Class<?>[] { AnalysisRequest.class, StaticDataInput.class })));
    }

    @Test void publicInstructionVocabularyAppendsTheRequiredControlAtomicAndMoveWideOperations() {
        assertArrayEquals(new String[] { "MRS", "BL", "STP", "SUB", "ADD", "CMP", "ADRP",
                        "LDR", "STR", "STLR", "MOV", "B", "B_COND", "CBZ", "CBNZ",
                        "TBZ", "TBNZ", "BR", "BLR", "RET", "CASA", "STSET", "STCLR",
                        "MOVZ", "MOVN", "MOVK" },
                java.util.Arrays.stream(Aarch64Instruction.Mnemonic.values())
                        .map(Enum::name).toArray(String[]::new));
    }

    @Test void codeMemberRelationDispatchIsASeparateSameVersionAndroidBridge() throws Exception {
        var method = KernelScan.class.getMethod("analyzeCodeMemberRelationsInternal",
                Arm64Image.class, CodeMemberRelationQuery.class,
                io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.Factory.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
    }

    @Test void deviceTreeFacadeConsumesPreparedFdtAndRemovesOldPublicSignature() throws Exception {
        var single = KernelExtractors.class.getMethod("scanDeviceTree", FdtBlob.class,
                DeviceTreeRecordSink.class);
        assertEquals(ExtractionOutcome.class, single.getReturnType());
        var overlay = KernelExtractors.class.getMethod("scanDeviceTree", FdtBlob.class,
                List.class, DeviceTreeRecordSink.class);
        var generic = (java.lang.reflect.ParameterizedType) overlay.getGenericParameterTypes()[1];
        assertEquals(FdtBlob.class, generic.getActualTypeArguments()[0]);
        assertFalse(java.util.Arrays.stream(KernelExtractors.class.getMethods()).anyMatch(method ->
                method.getName().equals("scanDeviceTree") && method.getParameterCount() == 3 &&
                        method.getParameterTypes()[0] == DeviceTreeView.class));
    }
}
