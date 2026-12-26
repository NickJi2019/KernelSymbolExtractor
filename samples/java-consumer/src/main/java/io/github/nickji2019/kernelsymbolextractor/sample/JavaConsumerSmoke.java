/*
 * Provides Java-facing examples and smoke checks for the published consumer API.
 */

package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfData;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.InitializedValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.MemberResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfDataRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.zip.GZIPOutputStream;

/** Compiled only against staged public Maven artifacts. */
public final class JavaConsumerSmoke {
    /** Prevents instantiation of the Java consumer utility. */
    private JavaConsumerSmoke() {}

    /** Runs the Java consumer smoke examples from the command line. */
    public static void main(String[] args) {
        if (!verifyExternalProviderAnalyzerContract())
            throw new IllegalStateException("external provider analyzer contract failed");
        DeviceTreeScanSmoke.verify();
        PhysicalLayoutSmoke.verify();
        verifyPreparedStaticDataFacade();
        verifyKernelResourcePreparation();
        verifyMetadataAvailability();
    }

    /** Extracts BTF facts from a kernel resource with the supplied streaming provider. */
    public static ExtractionOutcome<ProviderFactReport> extractBtf(
            KernelStreamingProvider<KernelResource> provider,
            AnalysisRequest request,
            KernelResource input) {
        return provider.extract(request, input);
    }

    /** Extracts symbol facts from a kernel resource with the supplied evidence provider. */
    public static ExtractionOutcome<ProviderFactReport> extractSymbols(
            KernelEvidenceProvider<KernelResource> provider,
            AnalysisRequest request,
            KernelResource input) {
        return provider.extract(request, input);
    }

    /** Analyzes prepared resources and external provider calls as one combined report. */
    public static ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            List<? extends ProviderCall<?>> externalCalls) {
        return KernelExtractors.analyzer().analyzePrepared(request, resources, externalCalls);
    }

    /** Analyzes prepared resources while applying supplied ARM64 text-image offsets. */
    public static ExtractionOutcome<CombinedFactReport> analyzePreparedWithImageOffsets(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            java.util.Map<Arm64Image, UInt64> textImageOffsets,
            List<? extends ProviderCall<?>> externalCalls) {
        return KernelExtractors.analyzer()
                .analyzePrepared(request, resources, textImageOffsets, externalCalls);
    }

    /** Constructs BTF material using the public Java-facing API. */
    public static BtfMaterial constructMaterial() {
        return new BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                new StableCode("btf.ready"),
                UInt64.fromBits(1),
                List.of(),
                BtfData.copyOf(ByteBuffer.wrap(new byte[] {1})));
    }

    /** Constructs a provider fact report using public report types. */
    public static ProviderFactReport constructReport() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "cred");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderAttempt attempt = providerAttempt();
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        true,
                        List.of(),
                        List.of(
                                new FactAttempt.FromProvider(
                                        query,
                                        attempt,
                                        FactAttempt.State.MISS,
                                        new StableCode("btf.absent"))),
                        List.of());
        return new ProviderFactReport(
                request,
                producerIdentity(),
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                List.of(),
                attempt);
    }

    /** Looks up a typed fact result for the requested query. */
    public static <T extends FactValue> FactResult<T> typedFact(
            FactReport report, FactQuery<T> query) {
        return report.result(query);
    }

    /** Returns the offset of a member path in the named type. */
    public static FactResult<FactValue.OffsetValue> memberOffset(
            FactReport report, String type, List<String> memberPath) {
        return report.result(
                FactQuery.memberOffset(
                        type, memberPath, new VerificationPolicy.RequireIndependentFamilies(1)));
    }

    /** Creates a JVM-backed BTF provider for Java consumers. */
    public static KernelStreamingProvider<KernelResource> btfFromJvm() {
        return KernelExtractors.btf();
    }

    /** Creates a JVM-backed symbol provider for Java consumers. */
    public static KernelEvidenceProvider<KernelResource> symbolsFromJvm() {
        return KernelExtractors.symbols();
    }

    /** Streams symbol records from the supplied resource to the caller's sink. */
    public static ExtractionOutcome<AnalysisSummary> scanSymbolRecords(
            KernelResource input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelExtractors.scanSymbols(input, selection, sink);
    }

    /**
     * Extracts prepared static-data facts for an image using dependency facts and its text offset.
     */
    public static ExtractionOutcome<ProviderFactReport> extractPreparedStaticData(
            AnalysisRequest request,
            Arm64Image image,
            FactReport dependencies,
            UInt64 textImageOffset) {
        return KernelExtractors.extractStaticData(request, image, dependencies, textImageOffset);
    }

    /** Checks the Java facade for prepared static-data queries and report contents. */
    private static void verifyPreparedStaticDataFacade() {
        ExtractionOutcome<ProviderFactReport> outcome =
                KernelExtractors.extractStaticData(null, null, null, null);
        if (!(outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected)
                || rejected.stage() != RejectionStage.REQUEST_VALIDATION
                || !"request.invalid/object.null".equals(rejected.failure().detailCode().value()))
            throw new IllegalStateException("prepared StaticData facade is not linked: " + outcome);

        byte[] imageBytes = resourceImage(256);
        ByteBuffer.wrap(imageBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(16, 256);
        imageBytes[64] = 0x5a;
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Reports the fixture source size. */
                            @Override
                            public long size() {
                                return imageBytes.length;
                            }

                            /** Reads the requested fixture byte range. */
                            @Override
                            public ByteChunk readFully(long offset, int length) {
                                return ByteChunk.copyOf(
                                        ByteBuffer.wrap(imageBytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Implements the close contract without releasing any resources. */
                            @Override
                            public void close() {}
                        };
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.InitializedObject object =
                FactQuery.initializedObject("init_smoke", "smoke", policy);
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), "smoke", policy);
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(object.scope(), "init_smoke", AddressSpace.TEXT_RELATIVE, policy);
        AnalysisRequest request = AnalysisRequest.of(layout, symbol, object);
        LayoutType.StructType layoutType =
                new LayoutType.StructType(
                        "smoke",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "value",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        ProviderFactReport btf =
                preparedDependencyReport(
                        request,
                        layout,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        new FactValue.StructLayoutValue(layoutType));
        ProviderFactReport symbols =
                preparedDependencyReport(
                        request,
                        symbol,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        new FactValue.AddressValue(
                                UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE));
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btf, symbols)))
                        .report();
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(source));
        if (!(preparation instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("prepared Image setup failed: " + preparation);
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> decoded =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            if (!(decoded instanceof ExtractionOutcome.Completed<ProviderFactReport> completed)
                    || completed.report().result(object).state() != FactState.VALUE
                    || completed.report().result(object).candidates().isEmpty())
                throw new IllegalStateException(
                        "prepared StaticData public call failed: " + decoded);
            FactValue.InitializedObjectValue value =
                    (FactValue.InitializedObjectValue)
                            completed.report().result(object).candidates().get(0).value();
            MemberResult.Value member = (MemberResult.Value) value.value().members().get(0).read();
            if (((InitializedValue.IntegerValue) member.value()).bits().toBits() != 0x5aL)
                throw new IllegalStateException("prepared StaticData value mismatch");
        } catch (IOException failure) {
            throw new IllegalStateException("prepared Image close failed", failure);
        }
    }

    /** Creates a dependency report entry for a declared fact and its source metadata. */
    private static ProviderFactReport preparedDependencyReport(
            AnalysisRequest request,
            FactQuery<?> declared,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            FactValue value) {
        ExtractorBuildIdentity producer = producerIdentity();
        ProviderAttempt provider =
                new ProviderAttempt(
                        kind,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("consumer.provider_completed"),
                        producer,
                        List.of());
        SourceAttempt source =
                new SourceAttempt(
                        declared.scope(),
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("consumer.source_ready"),
                        UInt64.fromBits(1),
                        provider);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (query.equals(declared)) entries.add(preparedCandidate(query, value, source, kind));
            else entries.add(externalUnsupported(query));
        }
        return new ProviderFactReport(request, producer, kind, entries, List.of(source), provider);
    }

    /** Creates a typed candidate entry from the query, value, source attempt, and provider. */
    private static <T extends FactValue> FactEntry<T> preparedCandidate(
            FactQuery<T> query, FactValue value, SourceAttempt source, ProviderKind kind) {
        T typed = query.valueClass().cast(value);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        EvidenceMethod.forQuery(kind, query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(0), UInt64.fromBits(1)),
                        List.of());
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        typed, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
    }

    /** Builds a request for initialized-object facts. */
    public static AnalysisRequest initializedObjectRequest() {
        return AnalysisRequest.of(FactQuery.initializedObject("init_cred", "cred"));
    }

    /** Exercises declared external facts and fail-closed rejection through the public analyzer. */
    public static boolean verifyExternalProviderAnalyzerContract() {
        FactQuery.TypeSize declared = FactQuery.typeSize("demo_record");
        FactQuery.TypeSize undeclared = FactQuery.typeSize("other_record");
        AnalysisRequest positiveRequest = AnalysisRequest.of(declared);
        KernelEvidenceProvider<String> positiveProvider =
                externalProvider(declared, positiveRequest);
        ExtractionOutcome<CombinedFactReport> positive =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                positiveRequest,
                                List.of(),
                                List.of(new ProviderCall<>(positiveProvider, "typed")));
        if (!(positive instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
            throw new IllegalStateException("declared candidate outcome: " + describe(positive));
        FactResult<FactValue.OffsetValue> positiveResult = completed.report().result(declared);
        if (!positiveResult.usable()
                || positiveResult.candidates().isEmpty()
                || ((FactValue.OffsetValue) positiveResult.candidates().get(0).value())
                                .value()
                                .toBits()
                        != 24L)
            throw new IllegalStateException(
                    "declared candidate result: "
                            + positiveResult.state()
                            + ", complete="
                            + positiveResult.complete()
                            + ", candidates="
                            + positiveResult.candidates().size());

        var mixed = AnalysisRequest.of(undeclared, declared);
        var filtered =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                mixed,
                                List.of(),
                                List.of(new ProviderCall<>(positiveProvider, "typed")));
        if (!(filtered instanceof ExtractionOutcome.Completed<CombinedFactReport> accepted)
                || !mixed.equals(accepted.report().request())
                || !accepted.report().result(declared).usable()
                || !accepted.report().result(undeclared).candidates().isEmpty()
                || accepted.report().result(undeclared).usable())
            throw new IllegalStateException("mixed provider outcome: " + describe(filtered));

        var unmatched =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                positiveRequest,
                                List.of(),
                                List.of(new ProviderCall<>(positiveProvider, "unrelated")));
        if (!(unmatched instanceof ExtractionOutcome.Completed<CombinedFactReport> skipped)
                || skipped.report().attempts().size() != 1
                || skipped.report().attempts().get(0).terminal()
                        != ProviderTerminalState.NOT_APPLICABLE
                || !"analysis.no_matching_query"
                        .equals(skipped.report().attempts().get(0).reason().value())
                || !skipped.report().result(declared).candidates().isEmpty())
            throw new IllegalStateException("unmatched provider outcome: " + describe(unmatched));

        // Deliberately return the caller's whole request instead of the selected subset.
        KernelEvidenceProvider<String> negativeProvider = externalProvider(declared, mixed);
        ExtractionOutcome<CombinedFactReport> negative =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                mixed,
                                List.of(),
                                List.of(new ProviderCall<>(negativeProvider, "typed")));
        if (!(negative instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected)
                || rejected.stage() != RejectionStage.REQUEST_VALIDATION
                || !"provider.report_capability_mismatch"
                        .equals(rejected.failure().detailCode().value()))
            throw new IllegalStateException("undeclared candidate outcome: " + describe(negative));
        return true;
    }

    /** Formats the stage and failure information of an extraction outcome. */
    private static String describe(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return "Rejected " + rejected.stage() + " " + rejected.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return "Failed " + failed.stage() + " " + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled)
            return "Cancelled " + cancelled.reason();
        return outcome.getClass().getSimpleName();
    }

    /** Checks Java-facing kernel resource preparation behavior. */
    private static void verifyKernelResourcePreparation() {
        byte[] image = resourceImage(ByteChunk.MAX_BYTES + 16);
        byte[] boundary = {11, 22, 33, 44, 55, 66, 77, 88};
        System.arraycopy(boundary, 0, image, ByteChunk.MAX_BYTES - 3, boundary.length);
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = source(image, reads, closes, -1, false, false);
        PreparationOutcome outcome = KernelResources.prepare(KernelSource.arm64Image(source));
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("Image preparation failed: " + outcome);
        try (PreparedResources resources = ready.resources()) {
            Arm64Image prepared = (Arm64Image) resources.resources().get(0);
            requireBytes(
                    new byte[] {'A', 'R', 'M', 'd'},
                    bytes(prepared.readFully(56, 4)),
                    "Image header");
            requireBytes(new byte[] {0, 0, 0, 0}, bytes(prepared.readFully(0, 4)), "zero offset");
            requireBytes(
                    new byte[] {0, 0, 0, 0},
                    bytes(prepared.readFully(127, 4)),
                    "nonsequential offset");
            requireBytes(
                    new byte[] {0}, bytes(prepared.readFully(prepared.size() - 1, 1)), "last byte");
            byte[] left = bytes(prepared.readFully(ByteChunk.MAX_BYTES - 4L, 8));
            byte[] overlap = bytes(prepared.readFully(ByteChunk.MAX_BYTES - 2L, 8));
            for (int index = 0; index < 6; index++)
                if (left[index + 2] != overlap[index])
                    throw new IllegalStateException("overlap read mismatch");
            requireBytes(
                    boundary,
                    bytes(prepared.readFully(ByteChunk.MAX_BYTES - 3L, boundary.length)),
                    "cross-chunk boundary");
            if (prepared.readFully(1, ByteChunk.MAX_BYTES).size() != ByteChunk.MAX_BYTES)
                throw new IllegalStateException("maximum ByteChunk read mismatch");
            int readsBeforeOversize = reads.get();
            try {
                prepared.readFully(0, ByteChunk.MAX_BYTES + 1);
                throw new IllegalStateException("oversized read unexpectedly succeeded");
            } catch (IllegalArgumentException expected) {
            }
            if (reads.get() != readsBeforeOversize)
                throw new IllegalStateException("oversized read reached the source");
            int readsBeforePastEnd = reads.get();
            try {
                prepared.readFully(prepared.size(), 1);
                throw new IllegalStateException("past-end read unexpectedly succeeded");
            } catch (IllegalArgumentException expected) {
            }
            if (reads.get() != readsBeforePastEnd)
                throw new IllegalStateException("past-end read reached the source");
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Image owner close failed", failure);
        }
        if (closes.get() != 1)
            throw new IllegalStateException("Image source close count: " + closes.get());
        verifyKernelResourceFaultPriorities();
        verifyDirectResourcePreparation();
        verifyFdtResourcePreparation();
    }

    /** Checks FDT extraction from supported prepared resource containers. */
    private static void verifyFdtResourcePreparation() {
        byte[] tree = fdtResourceBytes();
        AtomicInteger rawCloses = new AtomicInteger();
        verifyFdtSource(
                KernelSource.rawFdt(resourceSource(tree, rawCloses)),
                tree,
                DetectedFormat.FDT,
                0,
                tree.length,
                0,
                rawCloses);
        AtomicInteger vendorCloses = new AtomicInteger();
        verifyFdtSource(
                KernelSource.vendorBoot(
                        resourceSource(vendorBootResourceBytes(tree), vendorCloses)),
                tree,
                DetectedFormat.VENDOR_BOOT,
                4096,
                tree.length,
                0,
                vendorCloses);
        byte[] dtbo = dtboResourceBytes(tree);
        AtomicInteger dtboCloses = new AtomicInteger();
        PreparationOutcome dtboOutcome =
                KernelResources.prepare(KernelSource.dtbo(resourceSource(dtbo, dtboCloses)));
        if (!(dtboOutcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("DTBO preparation failed: " + dtboOutcome);
        FdtBlob dtboBlob;
        try (PreparedResources owner = ready.resources()) {
            dtboBlob =
                    owner.resources().stream()
                            .filter(FdtBlob.class::isInstance)
                            .map(FdtBlob.class::cast)
                            .findFirst()
                            .orElseThrow();
            FdtBlob.DtboEntry entry = dtboBlob.dtboEntry().orElseThrow();
            if (entry.id() != 0x80000001L
                    || entry.revision() != 0xffffffffL
                    || !entry.custom().equals(List.of(0L, 0x80000000L, 0xffffffffL, 3L))
                    || entry.declaredSize() != tree.length + 7L
                    || dtboBlob.size() != tree.length
                    || dtboBlob.origin().sourceLength().toBits() != tree.length + 7L
                    || dtboBlob.childIndex().orElse(-1) != 0)
                throw new IllegalStateException("DTBO metadata or padded input span mismatch");
            verifyFdtBytes(dtboBlob, tree);
        } catch (IOException failure) {
            throw new IllegalStateException("DTBO owner close failed", failure);
        }
        verifyClosedFdt(dtboBlob, dtboCloses);
        AtomicInteger elfCloses = new AtomicInteger();
        verifyFdtSource(
                KernelSource.elfWithDeviceTrees(resourceSource(elfResourceBytes(tree), elfCloses)),
                tree,
                DetectedFormat.ELF,
                4096,
                tree.length,
                null,
                elfCloses);
    }

    /** Checks FDT bytes, detected format, coordinates, child index, and lease close behavior. */
    private static void verifyFdtSource(
            KernelSource selected,
            byte[] expected,
            DetectedFormat format,
            long expectedOffset,
            long expectedLength,
            Integer expectedChild,
            AtomicInteger closes) {
        PreparationOutcome outcome = KernelResources.prepare(selected);
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("FDT preparation failed: " + outcome);
        FdtBlob blob;
        try (PreparedResources owner = ready.resources()) {
            blob =
                    owner.resources().stream()
                            .filter(FdtBlob.class::isInstance)
                            .map(FdtBlob.class::cast)
                            .findFirst()
                            .orElseThrow();
            if (blob.origin().format() != format
                    || blob.origin().sourceOffset().toBits() != expectedOffset
                    || blob.origin().sourceLength().toBits() != expectedLength
                    || blob.size() != expected.length)
                throw new IllegalStateException("FDT origin mismatch for " + selected.kind());
            if (expectedChild == null && blob.childIndex().isPresent()
                    || expectedChild != null && blob.childIndex().orElse(-1) != expectedChild)
                throw new IllegalStateException("FDT selector mismatch for " + selected.kind());
            verifyFdtBytes(blob, expected);
        } catch (IOException failure) {
            throw new IllegalStateException("FDT owner close failed", failure);
        }
        verifyClosedFdt(blob, closes);
    }

    /** Checks that the FDT blob is unusable after its resource owner closes. */
    private static void verifyClosedFdt(FdtBlob blob, AtomicInteger closes) {
        if (closes.get() != 1)
            throw new IllegalStateException("FDT source close count: " + closes.get());
        boolean rejected = false;
        try {
            blob.readFully(0, 1);
        } catch (IllegalStateException expected) {
            rejected = true;
        } catch (IOException failure) {
            throw new IllegalStateException("unexpected post-close read error", failure);
        }
        if (!rejected) throw new IllegalStateException("FDT read succeeded after owner close");
    }

    /** Checks that an FDT blob exposes the expected bytes. */
    private static void verifyFdtBytes(FdtBlob blob, byte[] expected) throws IOException {
        requireBytes(
                java.util.Arrays.copyOfRange(expected, 0, 8),
                bytes(blob.readFully(0, 8)),
                "FDT header");
        requireBytes(
                java.util.Arrays.copyOfRange(expected, 64, 72),
                bytes(blob.readFully(64, 8)),
                "FDT nonsequential read");
        requireBytes(
                java.util.Arrays.copyOfRange(expected, 68, 72),
                bytes(blob.readFully(68, 4)),
                "FDT boundary read");
        byte[] a = bytes(blob.readFully(0, 8));
        byte[] b = bytes(blob.readFully(4, 8));
        for (int i = 0; i < 4; i++)
            if (a[i + 4] != b[i]) throw new IllegalStateException("FDT overlapping read mismatch");
        try {
            blob.readFully(blob.size(), 1);
            throw new IllegalStateException("FDT past-end read succeeded");
        } catch (IllegalArgumentException expectedFailure) {
        }
    }

    /** Creates a byte-array source that counts lease closure. */
    private static ArtifactSource resourceSource(byte[] data, AtomicInteger closes) {
        AtomicInteger reads = new AtomicInteger();
        return source(data, reads, closes, -1, false, false);
    }

    /** Builds a small FDT resource fixture. */
    private static byte[] fdtResourceBytes() {
        byte[] bytes = new byte[72];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd00dfeed)
                .putInt(4, 72)
                .putInt(8, 56)
                .putInt(12, 72)
                .putInt(16, 40)
                .putInt(20, 17)
                .putInt(24, 16)
                .putInt(32, 0)
                .putInt(36, 16);
        b.putInt(56, 1).putInt(60, 0).putInt(64, 2).putInt(68, 9);
        return bytes;
    }

    /** Wraps an FDT fixture in a vendor boot resource. */
    private static byte[] vendorBootResourceBytes(byte[] tree) {
        int offset = 4096;
        byte[] bytes = new byte[offset + tree.length];
        System.arraycopy(
                "VNDRBOOT".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, bytes, 0, 8);
        ByteBuffer.wrap(bytes)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putInt(8, 3)
                .putInt(12, 4096)
                .putInt(24, 0)
                .putInt(2096, 2112)
                .putInt(2100, tree.length);
        System.arraycopy(tree, 0, bytes, offset, tree.length);
        return bytes;
    }

    /** Wraps an FDT fixture in a DTBO resource. */
    private static byte[] dtboResourceBytes(byte[] tree) {
        int offset = 64, declared = tree.length + 7;
        byte[] bytes = new byte[offset + declared];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd7b7ab1e)
                .putInt(4, bytes.length)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 1)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        b.putInt(32, declared)
                .putInt(36, offset)
                .putInt(40, 0x80000001)
                .putInt(44, 0xffffffff)
                .putInt(48, 0)
                .putInt(52, 0x80000000)
                .putInt(56, 0xffffffff)
                .putInt(60, 3);
        System.arraycopy(tree, 0, bytes, offset, tree.length);
        return bytes;
    }

    /** Wraps an FDT fixture in an ELF resource. */
    private static byte[] elfResourceBytes(byte[] tree) {
        int phoff = 64, segmentOffset = 4096;
        byte[] bytes = new byte[segmentOffset + tree.length];
        bytes[0] = 0x7f;
        bytes[1] = 'E';
        bytes[2] = 'L';
        bytes[3] = 'F';
        bytes[4] = 2;
        bytes[5] = 1;
        bytes[6] = 1;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(16, 2)
                .putInt(20, 1)
                .putLong(32, phoff)
                .putShort(52, (short) 64)
                .putShort(54, (short) 56)
                .putShort(56, (short) 1);
        b.putInt(phoff, 1)
                .putLong(phoff + 8, segmentOffset)
                .putLong(phoff + 32, tree.length)
                .putLong(phoff + 40, tree.length);
        System.arraycopy(tree, 0, bytes, segmentOffset, tree.length);
        return bytes;
    }

    /** Checks resource preparation for direct kernel resource inputs. */
    private static void verifyDirectResourcePreparation() {
        assertDirectBtf(SourceKind.RAW_BTF);
        assertDirectBtf(SourceKind.SYSFS_BTF_VMLINUX);
        assertMalformedDirectAttempt(
                new byte[] {(byte) 0x9f, (byte) 0xeb},
                source -> KernelSource.rawBtf(source, BtfTarget.AARCH64_LE));
        assertMalformedDirectAttempt(
                new byte[] {(byte) 0x9f, (byte) 0xeb},
                source -> KernelSource.sysfsBtf(source, BtfTarget.AARCH64_LE));
        byte[] btf = new byte[25];
        ByteBuffer header = ByteBuffer.wrap(btf).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        btf[0] = (byte) 0x9f;
        btf[1] = (byte) 0xeb;
        btf[2] = 1;
        header.putInt(4, 24);
        header.putInt(8, 0);
        header.putInt(12, 0);
        header.putInt(16, 0);
        header.putInt(20, 1);
        assertDirectText(SourceKind.SYSTEM_MAP, AddressSpace.STATIC_VIRTUAL, "0 T _stext\n");
        assertDirectText(
                SourceKind.KALLSYMS_TEXT,
                AddressSpace.RUNTIME_VIRTUAL,
                "ffffffffffffffff T _text\n");
        assertDirectText(
                SourceKind.PROC_KALLSYMS, AddressSpace.RUNTIME_VIRTUAL, "0 T _text [mod]\n");
        assertMalformedDirectAttempt(
                "0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                KernelSource::systemMap);
        assertMalformedDirectAttempt(
                "0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                source -> KernelSource.kallsymsText(source, AddressSpace.RUNTIME_VIRTUAL));
        assertMalformedDirectAttempt(
                "0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                KernelSource::procKallsyms);
        verifyElfVmlinuxPreparation();
    }

    /** Checks ELF vmlinux preparation through the Java consumer API. */
    private static void verifyElfVmlinuxPreparation() {
        byte[] elf = elfVmlinuxBytes();
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = source(elf, reads, closes, -1, false, false);
        PreparationOutcome outcome = KernelResources.prepare(KernelSource.elfVmlinux(source));
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("ELF preparation failed: " + outcome);
        try (PreparedResources owner = ready.resources()) {
            if (owner.resources().size() != 3) throw new IllegalStateException("ELF view count");
            if (!owner.attempts().stream()
                    .skip(1)
                    .map(ResourceAttempt::childIndex)
                    .toList()
                    .equals(List.of(2, 3, 6))) throw new IllegalStateException("ELF attempt order");
            ElfSymbolTable symbols = null;
            ElfDataRegion data = null;
            BtfTable btf = null;
            for (KernelResource resource : owner.resources()) {
                if (resource instanceof ElfSymbolTable value) symbols = value;
                else if (resource instanceof ElfDataRegion value) data = value;
                else if (resource instanceof BtfTable value) btf = value;
            }
            if (symbols == null || data == null || btf == null)
                throw new IllegalStateException("ELF public view types");
            if (symbols.sectionIndex() != 3
                    || symbols.elfMachine() != 183
                    || symbols.addressSpace() != AddressSpace.STATIC_VIRTUAL
                    || data.sectionIndex() != 6
                    || btf.sectionIndex().orElse(-1) != 2)
                throw new IllegalStateException("ELF section metadata");
            verifyElfCoordinates(
                    btf,
                    source,
                    556,
                    25,
                    DetectedFormat.RAW_BTF,
                    ArtifactConversionOperation.ELF_BTF_SECTION);
            verifyElfCoordinates(
                    symbols,
                    source,
                    581,
                    24,
                    DetectedFormat.ELF_SYMBOL_TABLE,
                    ArtifactConversionOperation.ELF_SECTION_SLICE);
            verifyElfCoordinates(
                    data,
                    source,
                    622,
                    16,
                    DetectedFormat.ELF_DATA_REGION,
                    ArtifactConversionOperation.ELF_SECTION_SLICE);
            requireBytes(
                    new byte[] {(byte) 0x9f, (byte) 0xeb, 1, 0},
                    bytes(btf.readFully(0, 4)),
                    "ELF BTF start");
            requireBytes(
                    new byte[] {0, 0, 0, 0}, bytes(btf.readFully(21, 4)), "ELF BTF end boundary");
            requireBytes(
                    new byte[] {0, 0, 0, 0}, bytes(symbols.readFully(0, 4)), "ELF symbol sentinel");
            requireBytes(
                    new byte[] {0, 0, 0, 0},
                    bytes(symbols.readFully(20, 4)),
                    "ELF symbol end boundary");
            requireBytes(
                    new byte[] {16, 17, 18, 19}, bytes(data.readFully(0, 4)), "ELF data prefix");
            requireBytes(
                    new byte[] {28, 29, 30, 31},
                    bytes(data.readFully(12, 4)),
                    "ELF data random window");
            requireBytes(new byte[] {31}, bytes(data.readFully(15, 1)), "ELF data end boundary");
        } catch (IOException failure) {
            throw new IllegalStateException("ELF owner close failed", failure);
        }
        if (closes.get() != 1)
            throw new IllegalStateException("ELF root close count: " + closes.get());
    }

    /** Checks source coordinates and conversion metadata for the prepared ELF resource. */
    private static void verifyElfCoordinates(
            KernelResource resource,
            ArtifactSource source,
            long inputOffset,
            long inputLength,
            DetectedFormat stepFormat,
            ArtifactConversionOperation operation) {
        ResourceOrigin origin = resource.origin();
        if (origin.root() != source
                || origin.sourceKind() != SourceKind.ELF_VMLINUX
                || origin.format() != DetectedFormat.ELF
                || origin.sourceOffset().toBits() != inputOffset
                || origin.sourceLength().toBits() != inputLength
                || origin.steps().size() != 1
                || origin.mappings().size() != 1)
            throw new IllegalStateException(
                    "ELF origin mismatch for " + resource.getClass().getSimpleName());
        ArtifactConversionStep step = origin.steps().get(0);
        if (step.operation() != operation
                || step.inputOffset().toBits() != inputOffset
                || step.inputLength().toBits() != inputLength
                || step.outputFormat() != stepFormat
                || step.outputByteCount().toBits() != resource.size())
            throw new IllegalStateException("ELF conversion step mismatch");
        if (!(origin.mappings().get(0) instanceof CoordinateMapping.Exact exact)
                || exact.inputOffset().toBits() != inputOffset
                || exact.outputOffset().toBits() != 0
                || exact.length().toBits() != resource.size())
            throw new IllegalStateException("ELF mapping mismatch");
    }

    /** Builds an ELF vmlinux fixture with the sections needed by the test. */
    private static byte[] elfVmlinuxBytes() {
        byte[] names = {
            0, '.', 's', 'h', 's', 't', 'r', 't', 'a', 'b', 0, '.', 'B', 'T', 'F', 0, '.', 's', 'y',
            'm', 't', 'a', 'b', 0, '.', 's', 't', 'r', 't', 'a', 'b', 0, '.', 't', 'e', 'x', 't', 0,
            '.', 'd', 'a', 't', 'a', 0
        };
        int shoff = 64, count = 7, nameOff = shoff + count * 64, btfOff = nameOff + names.length;
        int symOff = btfOff + 25,
                strOff = symOff + 24,
                textOff = strOff + 1,
                dataOff = textOff + 16;
        ByteBuffer elf = ByteBuffer.allocate(dataOff + 16).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        elf.put(0, (byte) 0x7f).put(1, (byte) 'E').put(2, (byte) 'L').put(3, (byte) 'F');
        elf.put(4, (byte) 2)
                .put(5, (byte) 1)
                .put(6, (byte) 1)
                .putShort(16, (short) 3)
                .putShort(18, (short) 183)
                .putInt(20, 1)
                .putLong(40, shoff)
                .putShort(52, (short) 64)
                .putShort(58, (short) 64)
                .putShort(60, (short) count)
                .putShort(62, (short) 1);
        section(
                elf,
                shoff,
                1,
                nameIndex(names, ".shstrtab"),
                3,
                0,
                0,
                nameOff,
                names.length,
                0,
                0,
                1,
                0);
        section(elf, shoff, 2, nameIndex(names, ".BTF"), 1, 2, 0, btfOff, 25, 0, 0, 1, 0);
        section(elf, shoff, 3, nameIndex(names, ".symtab"), 2, 0, 0, symOff, 24, 4, 0, 8, 24);
        section(elf, shoff, 4, nameIndex(names, ".strtab"), 3, 0, 0, strOff, 1, 0, 0, 1, 0);
        section(elf, shoff, 5, nameIndex(names, ".text"), 1, 6, 0x1000, textOff, 16, 0, 0, 4, 0);
        section(elf, shoff, 6, nameIndex(names, ".data"), 1, 2, 0x2000, dataOff, 16, 0, 0, 4, 0);
        elf.position(nameOff);
        elf.put(names);
        elf.put(btfOff, (byte) 0x9f)
                .put(btfOff + 1, (byte) 0xeb)
                .put(btfOff + 2, (byte) 1)
                .putInt(btfOff + 4, 24)
                .putInt(btfOff + 8, 0)
                .putInt(btfOff + 12, 0)
                .putInt(btfOff + 16, 0)
                .putInt(btfOff + 20, 1)
                .put(btfOff + 24, (byte) 0);
        for (int i = 0; i < 16; i++) {
            elf.put(textOff + i, (byte) (0x7f - i));
            elf.put(dataOff + i, (byte) (i + 16));
        }
        return elf.array();
    }

    /** Returns the index of a string in an ELF name table. */
    private static int nameIndex(byte[] names, String value) {
        byte[] needle = value.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer:
        for (int i = 1; i + needle.length < names.length; i++) {
            for (int j = 0; j < needle.length; j++) if (names[i + j] != needle[j]) continue outer;
            if (names[i + needle.length] == 0) return i;
        }
        throw new IllegalArgumentException("missing ELF name: " + value);
    }

    /** Writes the specified ELF section header into a section table. */
    private static void section(
            ByteBuffer elf,
            int table,
            int index,
            int name,
            int type,
            long flags,
            long address,
            long offset,
            long size,
            int link,
            int info,
            int align,
            int entrySize) {
        int p = table + index * 64;
        elf.putInt(p, name)
                .putInt(p + 4, type)
                .putLong(p + 8, flags)
                .putLong(p + 16, address)
                .putLong(p + 24, offset)
                .putLong(p + 32, size)
                .putInt(p + 40, link)
                .putInt(p + 44, info)
                .putLong(p + 48, align)
                .putLong(p + 56, entrySize);
    }

    /** Checks metadata fact availability for closed and missing prepared inputs. */
    static void verifyMetadataAvailability() {
        var size = FactQuery.typeSize("int");
        var strict =
                FactQuery.typeSize("int", new VerificationPolicy.RequireIndependentFamilies(2));
        var missing = FactQuery.typeSize("absent");
        var empty = completedReport(AnalysisRequest.of(size), List.of());
        checkNoValue(empty.result(size), false, FactAttempt.State.NO_INPUT, "analysis.no_input");

        // A raw table with one 4-byte integer type and no other declarations.
        byte[] table =
                ByteBuffer.allocate(45)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        .putShort((short) 0xeb9f)
                        .put((byte) 1)
                        .put((byte) 0)
                        .putInt(24)
                        .putInt(0)
                        .putInt(16)
                        .putInt(16)
                        .putInt(5)
                        .putInt(1)
                        .putInt(1 << 24)
                        .putInt(4)
                        .putInt(32)
                        .put(ascii("\0int\0"))
                        .array();
        // Direct calls own and close each source; configuration remains reusable and input-free.
        var directCloses = new AtomicInteger();
        var directQuery = FactQuery.typeSize("int", ProviderKind.BTF);
        var directSource =
                KernelSource.rawBtf(resourceSource(table, directCloses), BtfTarget.AARCH64_LE);
        var single = KernelExtractors.extract(directSource, directQuery);
        var multiple =
                KernelExtractors.extract(
                        List.of(
                                directSource,
                                KernelSource.rawBtf(
                                        resourceSource(table, directCloses), BtfTarget.AARCH64_LE)),
                        directQuery);
        for (var materialized : List.of(single, multiple)) {
            var directResult = materialized.result(directQuery);
            if (!directResult.usable()
                    || directResult.candidates().get(0).value().value().toBits() != 4)
                throw new IllegalStateException(
                        "direct extraction example failed: " + directResult);
        }
        if (directCloses.get() != 3)
            throw new IllegalStateException("direct calls leaked a source lease");

        var closes = new AtomicInteger();
        CombinedFactReport typed;
        try (var owner =
                prepareOne(
                        KernelSource.rawBtf(resourceSource(table, closes), BtfTarget.AARCH64_LE))) {
            typed = completedReport(AnalysisRequest.of(size, strict, missing), owner.resources());
        } catch (IOException failure) {
            throw new IllegalStateException("type table close failed", failure);
        }
        if (closes.get() != 1) throw new IllegalStateException("table source close count");
        for (var query : List.of(size, strict)) {
            var result = typed.result(query);
            if (result.state() != FactState.VALUE
                    || !result.complete()
                    || result.usable() != (query == size)
                    || result.candidates().size() != 1
                    || result.candidates().get(0).value().value().toBits() != 4
                    || result.candidates().get(0).policySatisfied() != (query == size))
                throw new IllegalStateException("unexpected type result for " + query);
        }
        checkNoValue(typed.result(missing), true, FactAttempt.State.MISS, "btf.not_found");

        var label = FactQuery.symbol("demo_item", AddressSpace.STATIC_VIRTUAL);
        var independent = FactQuery.symbol("demo_item", AddressSpace.RUNTIME_VIRTUAL);
        var imageCloses = new AtomicInteger();
        var textCloses = new AtomicInteger();
        var otherCloses = new AtomicInteger();
        byte[] row = ascii("0000000000001200 D demo_item\n");
        CombinedFactReport mixed;
        try (var image =
                        prepareOne(
                                KernelSource.arm64Image(
                                        resourceSource(resourceImage(256), imageCloses)));
                var text = prepareOne(KernelSource.systemMap(resourceSource(row, textCloses)));
                var other =
                        prepareOne(
                                KernelSource.kallsymsText(
                                        resourceSource(row, otherCloses),
                                        AddressSpace.RUNTIME_VIRTUAL))) {
            mixed =
                    completedReport(
                            AnalysisRequest.of(size, label, independent),
                            List.of(
                                    image.resources().get(0),
                                    text.resources().get(0),
                                    other.resources().get(0)));
        } catch (IOException failure) {
            throw new IllegalStateException("mixed source close failed", failure);
        }
        if (imageCloses.get() != 1 || textCloses.get() != 1 || otherCloses.get() != 1)
            throw new IllegalStateException("mixed source close count");
        var absent = mixed.result(size);
        checkNoValue(absent, false, FactAttempt.State.UNAVAILABLE, "btf.no_table");
        if (!(absent.attempts().get(0) instanceof FactAttempt.FromSource attempt)
                || attempt.source().state() != SourceState.BTF_ABSENT)
            throw new IllegalStateException("missing table lost its source state");
        // The Image also participates in the static query, but not in the runtime query.
        var shared = mixed.result(label);
        if (shared.attempts().stream()
                .noneMatch(
                        item ->
                                item instanceof FactAttempt.FromSource source
                                        && source.state() == FactAttempt.State.UNAVAILABLE
                                        && source.source().sourceKind() == SourceKind.ARM64_IMAGE
                                        && source.source().state() == SourceState.FORMAT_UNSUPPORTED
                                        && source.reason()
                                                .value()
                                                .equals("symbol.image_size_unavailable")))
            throw new IllegalStateException("missing Image attempt: " + shared.attempts());
        checkTextResult(shared, SourceKind.SYSTEM_MAP, false);
        checkTextResult(mixed.result(independent), SourceKind.KALLSYMS_TEXT, true);
    }

    /** Checks the expected text address result and report completeness. */
    private static void checkTextResult(
            FactResult<FactValue.AddressValue> result, SourceKind kind, boolean complete) {
        if (result.state() != FactState.VALUE
                || result.complete() != complete
                || result.usable() != complete
                || result.candidates().size() != 1
                || !result.candidates().get(0).policySatisfied()
                || result.candidates().get(0).value().value().toBits() != 0x1200
                || result.candidates().get(0).evidence().get(0).source().sourceKind() != kind)
            throw new IllegalStateException(
                    "unexpected "
                            + kind
                            + " result: "
                            + result.state()
                            + ", complete="
                            + result.complete()
                            + ", attempts="
                            + result.attempts());
    }

    /** Prepares one kernel source and returns its resource owner. */
    private static PreparedResources prepareOne(KernelSource source) throws IOException {
        var outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("preparation did not complete for " + source.kind());
        if (ready.resources().resources().size() != 1) {
            ready.resources().close();
            throw new IllegalStateException("expected one resource for " + source.kind());
        }
        return ready.resources();
    }

    /** Creates a completed analyzer report for the supplied request and resources. */
    private static CombinedFactReport completedReport(
            AnalysisRequest request, List<? extends KernelResource> inputs) {
        var outcome = analyzePrepared(request, inputs, List.of());
        if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done))
            throw new IllegalStateException("metadata analysis did not complete: " + outcome);
        return done.report();
    }

    /** Checks an unavailable fact's completeness, state, and explanation. */
    private static void checkNoValue(
            FactResult<?> result, boolean complete, FactAttempt.State state, String reason) {
        if (result.state() != FactState.NO_CANDIDATE
                || result.complete() != complete
                || result.usable()
                || !result.candidates().isEmpty()
                || result.attempts().size() != 1
                || result.attempts().get(0).state() != state
                || !reason.equals(result.attempts().get(0).reason().value()))
            throw new IllegalStateException(
                    "expected " + reason + ", got " + result.state() + " " + result.attempts());
    }

    /** Checks direct BTF extraction for the supplied source kind. */
    private static void assertDirectBtf(SourceKind kind) {
        byte[] btf = new byte[25];
        ByteBuffer header = ByteBuffer.wrap(btf).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        btf[0] = (byte) 0x9f;
        btf[1] = (byte) 0xeb;
        btf[2] = 1;
        header.putInt(4, 24);
        header.putInt(8, 0);
        header.putInt(12, 0);
        header.putInt(16, 0);
        header.putInt(20, 1);
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource input = source(btf, reads, closes, -1, false, false);
        KernelSource source =
                kind == SourceKind.RAW_BTF
                        ? KernelSource.rawBtf(input, BtfTarget.AARCH64_LE)
                        : KernelSource.sysfsBtf(input, BtfTarget.AARCH64_LE);
        PreparationOutcome outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready)
                || ready.resources().resources().size() != 1
                || !(ready.resources().resources().get(0) instanceof BtfTable table))
            throw new IllegalStateException(kind + " preparation mismatch: " + outcome);
        if (table.target() != BtfTarget.AARCH64_LE
                || table.endianness() != Endianness.LITTLE
                || table.size() != btf.length
                || table.origin().root() != input
                || table.origin().sourceKind() != kind
                || table.origin().format() != DetectedFormat.RAW_BTF)
            throw new IllegalStateException(kind + " metadata mismatch");
        requireBytes(
                new byte[] {(byte) 0x9f, (byte) 0xeb, 1, 0},
                bytes(readResource(table, 0, 4)),
                kind + " prefix");
        requireBytes(
                new byte[] {1, 0, 0, 0}, bytes(readResource(table, 20, 4)), kind + " tail window");
        int readsBeforeInvalid = reads.get();
        assertRejectedRead(table, table.size(), 1, IllegalArgumentException.class);
        assertRejectedRead(table, 0, ByteChunk.MAX_BYTES + 1, IllegalArgumentException.class);
        if (reads.get() != readsBeforeInvalid)
            throw new IllegalStateException(kind + " invalid read reached source");
        closeDirectOwner(ready.resources(), table, closes, kind.toString());
    }

    /** Checks that a resource rejects an out-of-contract read with the expected exception type. */
    private static void assertRejectedRead(
            KernelResource resource,
            long offset,
            int length,
            Class<? extends RuntimeException> expectedType) {
        try {
            resource.readFully(offset, length);
        } catch (RuntimeException failure) {
            if (expectedType.isInstance(failure)) return;
            throw new IllegalStateException("wrong rejected-read exception", failure);
        } catch (IOException failure) {
            throw new IllegalStateException("wrong rejected-read exception", failure);
        }
        throw new IllegalStateException("invalid direct resource read succeeded");
    }

    /** Checks that malformed direct resource input produces a failed preparation attempt. */
    private static void assertMalformedDirectAttempt(
            byte[] input, Function<ArtifactSource, KernelSource> factory) {
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource root =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the direct-input fixture size. */
                        @Override
                        public long size() {
                            return input.length;
                        }

                        /** Reads a requested range from the direct-input fixture. */
                        @Override
                        public ByteChunk readFully(long offset, int length) {
                            reads.incrementAndGet();
                            return ByteChunk.copyOf(
                                    ByteBuffer.wrap(input, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /** Closes the direct-input source. */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        KernelSource source = factory.apply(root);
        PreparationOutcome outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready)
                || !ready.resources().resources().isEmpty())
            throw new IllegalStateException(
                    "malformed direct source did not return empty Ready: " + outcome);
        ResourceAttempt attempt = ready.resources().attempts().get(0);
        String expectedCode =
                source.kind() == SourceKind.RAW_BTF || source.kind() == SourceKind.SYSFS_BTF_VMLINUX
                        ? "btf.malformed"
                        : "symbol.text_malformed";
        SourceState expectedState =
                source.kind() == SourceKind.RAW_BTF || source.kind() == SourceKind.SYSFS_BTF_VMLINUX
                        ? SourceState.BTF_CORRUPT
                        : SourceState.SOURCE_CORRUPT;
        if (attempt.root() != root
                || attempt.state() != expectedState
                || !expectedCode.equals(attempt.code().value()))
            throw new IllegalStateException("malformed direct attempt mismatch: " + attempt);
        if (opens.get() != 1)
            throw new IllegalStateException("malformed direct source open count: " + opens.get());
        try {
            ready.resources().close();
        } catch (IOException failure) {
            throw new IllegalStateException("malformed source owner close failed", failure);
        }
        if (closes.get() != 1)
            throw new IllegalStateException("malformed direct source close count: " + closes.get());
    }

    /**
     * Checks direct text extraction against the expected source kind, address space, and text
     * content.
     */
    private static void assertDirectText(
            SourceKind kind, AddressSpace expectedSpace, String expectedText) {
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        byte[] expected = ascii(expectedText);
        ArtifactSource counted = source(expected, reads, closes, -1, false, false);
        KernelSource direct =
                switch (kind) {
                    case SYSTEM_MAP -> KernelSource.systemMap(counted);
                    case KALLSYMS_TEXT -> KernelSource.kallsymsText(counted, expectedSpace);
                    case PROC_KALLSYMS -> KernelSource.procKallsyms(counted);
                    default -> throw new IllegalArgumentException("unexpected direct text source");
                };
        PreparationOutcome outcome = KernelResources.prepare(direct);
        if (!(outcome instanceof PreparationOutcome.Ready ready)
                || ready.resources().resources().size() != 1
                || !(ready.resources().resources().get(0) instanceof SymbolText symbols))
            throw new IllegalStateException("symbol text preparation mismatch: " + outcome);
        if (symbols.addressSpace() != expectedSpace
                || symbols.size() != expected.length
                || symbols.origin().root() != direct.source()
                || symbols.origin().sourceKind() != direct.kind()
                || symbols.origin().format() != DetectedFormat.SYMBOL_TEXT)
            throw new IllegalStateException("symbol text metadata mismatch: " + direct.kind());
        requireBytes(
                java.util.Arrays.copyOfRange(expected, 2, Math.min(6, expected.length)),
                bytes(readResource(symbols, 2, Math.min(4, expected.length - 2))),
                direct.kind() + " bytes");
        requireBytes(
                new byte[] {expected[expected.length - 1]},
                bytes(readResource(symbols, expected.length - 1, 1)),
                direct.kind() + " last byte");
        int readsBeforeInvalid = reads.get();
        assertRejectedRead(symbols, symbols.size(), 1, IllegalArgumentException.class);
        assertRejectedRead(symbols, 0, ByteChunk.MAX_BYTES + 1, IllegalArgumentException.class);
        if (reads.get() != readsBeforeInvalid)
            throw new IllegalStateException(direct.kind() + " invalid read reached source");
        closeDirectOwner(ready.resources(), symbols, closes, direct.kind().toString());
    }

    /** Closes a prepared owner and checks exactly one close of the direct resource. */
    private static void closeDirectOwner(
            PreparedResources owner, KernelResource resource, AtomicInteger closes, String label) {
        try {
            owner.close();
        } catch (IOException failure) {
            throw new IllegalStateException(label + " close failed", failure);
        }
        if (closes.get() != 1)
            throw new IllegalStateException(label + " close count: " + closes.get());
        boolean rejected = false;
        try {
            resource.readFully(0, 1);
        } catch (IllegalStateException expected) {
            rejected = true;
        } catch (IOException failure) {
            throw new IllegalStateException(label + " post-close read type", failure);
        }
        if (!rejected) throw new IllegalStateException(label + " read succeeded after close");
    }

    /** Reads a requested kernel resource range. */
    private static ByteChunk readResource(KernelResource resource, long offset, int length) {
        try {
            return resource.readFully(offset, length);
        } catch (IOException failure) {
            throw new IllegalStateException("direct resource read failed", failure);
        }
    }

    /** Encodes fixture text as ASCII bytes. */
    private static byte[] ascii(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** Checks preparation failure priority when resource reads, interruption, and cleanup fail. */
    private static void verifyKernelResourceFaultPriorities() {
        byte[] image = resourceImage(128);
        ArtifactSource openFailure =
                () -> {
                    throw new IOException("open");
                };
        expectFailure(
                KernelResources.prepare(KernelSource.arm64Image(openFailure)),
                FailureStage.RESOURCE,
                "resource.open_failed");

        AtomicInteger readCloses = new AtomicInteger();
        ArtifactSource readFailure =
                source(image, new AtomicInteger(), readCloses, 1, false, false);
        expectFailure(
                KernelResources.prepare(KernelSource.arm64Image(readFailure)),
                FailureStage.RESOURCE,
                "resource.read_failed");
        if (readCloses.get() != 1)
            throw new IllegalStateException("read failure did not close source");

        AtomicInteger interruptReadCalls = new AtomicInteger();
        AtomicInteger interruptReadCloses = new AtomicInteger();
        ArtifactSource interruptReadFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Reports the fault-source size. */
                            @Override
                            public long size() {
                                return image.length;
                            }

                            /** Reads the requested range or triggers the configured I/O fault. */
                            @Override
                            public ByteChunk readFully(long offset, int length) throws IOException {
                                interruptReadCalls.incrementAndGet();
                                Thread.currentThread().interrupt();
                                throw new IOException("interrupted read");
                            }

                            /** Closes the fault-injection source. */
                            @Override
                            public void close() {
                                interruptReadCloses.incrementAndGet();
                            }
                        };
        Thread.interrupted();
        try {
            PreparationOutcome cancelled =
                    KernelResources.prepare(KernelSource.arm64Image(interruptReadFailure));
            if (!(cancelled instanceof PreparationOutcome.Cancelled)
                    || interruptReadCalls.get() != 1
                    || interruptReadCloses.get() != 1
                    || !Thread.currentThread().isInterrupted())
                throw new IllegalStateException(
                        "acquired-lease interrupt/read cancellation mismatch: " + cancelled);
        } finally {
            Thread.interrupted();
        }

        ArtifactSource shortRead =
                source(image, new AtomicInteger(), new AtomicInteger(), 0, true, false);
        expectFailure(
                KernelResources.prepare(KernelSource.arm64Image(shortRead)),
                FailureStage.COORDINATION,
                "input.source_contract");

        try {
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(encoded)) {
                gzip.write(image);
            }
            AtomicInteger compressedReads = new AtomicInteger();
            AtomicInteger compressedCloses = new AtomicInteger();
            ArtifactSource failDuringDecode =
                    source(
                            encoded.toByteArray(),
                            compressedReads,
                            compressedCloses,
                            3,
                            false,
                            false);
            expectFailure(
                    KernelResources.prepare(KernelSource.arm64Image(failDuringDecode)),
                    FailureStage.RESOURCE,
                    "resource.read_failed");
            if (compressedReads.get() < 3 || compressedCloses.get() != 1)
                throw new IllegalStateException("decode read fault/source close behavior mismatch");
        } catch (IOException failure) {
            throw new IllegalStateException("cannot build gzip fixture", failure);
        }

        AtomicInteger cleanupCloses = new AtomicInteger();
        ArtifactSource cleanupAfterInterrupt =
                source(image, new AtomicInteger(), cleanupCloses, 1, false, true);
        try {
            PreparationOutcome interrupted =
                    KernelResources.prepare(KernelSource.arm64Image(cleanupAfterInterrupt));
            expectFailure(interrupted, FailureStage.CLEANUP, "resource.cleanup_failed");
            if (!Thread.currentThread().isInterrupted() || cleanupCloses.get() != 1)
                throw new IllegalStateException(
                        "cleanup failure lost cancellation or source close");
        } finally {
            Thread.interrupted();
        }

        AtomicInteger closeFaults = new AtomicInteger();
        ArtifactSource closeFailure =
                source(image, new AtomicInteger(), closeFaults, -1, false, true);
        PreparationOutcome.Ready ready =
                (PreparationOutcome.Ready)
                        KernelResources.prepare(KernelSource.arm64Image(closeFailure));
        try {
            ready.resources().close();
            throw new IllegalStateException("source close fault unexpectedly succeeded");
        } catch (IOException expected) {
            if (!"injected close failure".equals(expected.getMessage()) || closeFaults.get() != 1)
                throw new IllegalStateException("source close failure mapping mismatch", expected);
        }

        AtomicInteger opens = new AtomicInteger();
        Thread.currentThread().interrupt();
        try {
            PreparationOutcome cancelled =
                    KernelResources.prepare(
                            KernelSource.arm64Image(
                                    () -> {
                                        opens.incrementAndGet();
                                        throw new IOException("must not open");
                                    }));
            if (!(cancelled instanceof PreparationOutcome.Cancelled)
                    || opens.get() != 0
                    || !Thread.currentThread().isInterrupted())
                throw new IllegalStateException(
                        "pre-interrupted preparation mismatch: " + cancelled);
        } finally {
            Thread.interrupted();
        }
    }

    /** Builds a resource image of the requested length. */
    private static byte[] resourceImage(int size) {
        byte[] image = new byte[size];
        ByteBuffer header = ByteBuffer.wrap(image).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        header.putLong(16, 0);
        header.putLong(24, 0);
        header.put(56, (byte) 'A');
        header.put(57, (byte) 'R');
        header.put(58, (byte) 'M');
        header.put(59, (byte) 'd');
        return image;
    }

    /**
     * Creates a counted source with configurable read, short-read, interruption, and close faults.
     */
    private static ArtifactSource source(
            byte[] bytes,
            AtomicInteger reads,
            AtomicInteger closes,
            int failOnRead,
            boolean shortRead,
            boolean interruptAndCloseFailure) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Reports the generated source size. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Counts reads and returns the requested bytes or configured failure. */
                    @Override
                    public ByteChunk readFully(long offset, int length) throws IOException {
                        int call = reads.incrementAndGet();
                        if (call == failOnRead) {
                            if (interruptAndCloseFailure) Thread.currentThread().interrupt();
                            throw new IOException("injected read failure");
                        }
                        int actualLength = shortRead ? length - 1 : length;
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), actualLength)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Counts source closure and may raise the configured close error. */
                    @Override
                    public void close() throws IOException {
                        closes.incrementAndGet();
                        if (interruptAndCloseFailure)
                            throw new IOException("injected close failure");
                    }
                };
    }

    /** Checks failure stage and code in a resource preparation outcome. */
    private static void expectFailure(PreparationOutcome outcome, FailureStage stage, String code) {
        if (!(outcome instanceof PreparationOutcome.Failed failed)
                || failed.stage() != stage
                || !code.equals(failed.failure().code().value()))
            throw new IllegalStateException("unexpected preparation failure: " + outcome);
    }

    /** Copies the remaining bytes from a chunk into a byte array. */
    private static byte[] bytes(ByteChunk chunk) {
        ByteBuffer view = chunk.asReadOnlyBuffer();
        byte[] result = new byte[view.remaining()];
        view.get(result);
        return result;
    }

    /** Checks byte equality and reports the fixture label on mismatch. */
    private static void requireBytes(byte[] expected, byte[] actual, String label) {
        if (!java.util.Arrays.equals(expected, actual))
            throw new IllegalStateException(label + " mismatch");
    }

    /** Creates an external evidence provider that returns the supplied request identity. */
    private static KernelEvidenceProvider<String> externalProvider(
            FactQuery.TypeSize declared, AnalysisRequest returnedRequest) {
        ExtractorBuildIdentity producer = producerIdentity();
        return new KernelEvidenceProvider<>() {
            /** Returns the provider kind used by the test provider. */
            @Override
            public ProviderKind kind() {
                return ProviderKind.BTF;
            }

            /** Reports whether the provider supports the requested fact and input. */
            @Override
            public boolean supports(FactQuery<?> requested, String input) {
                return "typed".equals(input) && declared.equals(requested);
            }

            /** Returns the external provider's report for the supplied request and input. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, String input) {
                if (!"typed".equals(input) || !request.queries().equals(List.of(declared)))
                    throw new AssertionError("extract received an unsupported input or query");
                ProviderAttempt provider =
                        new ProviderAttempt(
                                kind(),
                                ProviderTerminalState.COMPLETED,
                                new StableCode("external.completed"),
                                producer,
                                List.of());
                SourceAttempt source =
                        new SourceAttempt(
                                declared.scope(),
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF,
                                SourceState.READY,
                                new StableCode("external.ready"),
                                UInt64.fromBits(1),
                                provider);
                var entries = new ArrayList<FactEntry<?>>();
                for (FactQuery<?> query : returnedRequest.queries())
                    entries.add(externalCandidate(query, source));
                ProviderFactReport report =
                        new ProviderFactReport(
                                returnedRequest,
                                producer,
                                kind(),
                                entries,
                                List.of(source),
                                provider);
                return new ExtractionOutcome.Completed<>(report);
            }
        };
    }

    /** Creates a typed candidate entry for an external provider result. */
    private static <T extends FactValue> FactEntry<T> externalCandidate(
            FactQuery<T> query, SourceAttempt source) {
        FactValue value = new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE);
        T typed = query.valueClass().cast(value);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(0), UInt64.fromBits(1)),
                        List.of());
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        typed, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactResult<T> result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    /** Creates an unsupported entry for the requested fact query. */
    private static <T extends FactValue> FactEntry<T> externalUnsupported(FactQuery<T> query) {
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
    }

    /** Returns the build identity used for the sample producer. */
    private static ExtractorBuildIdentity producerIdentity() {
        FactQuery.SymbolLookup identityQuery =
                FactQuery.symbol(
                        "build_identity_probe",
                        AddressSpace.STATIC_VIRTUAL,
                        SymbolFilter.any(),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(identityQuery);
        byte[] identityBytes =
                "1000 T build_identity_probe\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ArtifactSource identitySource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Reports the final fixture source size. */
                            @Override
                            public long size() {
                                return identityBytes.length;
                            }

                            /** Reads the requested fixture range. */
                            @Override
                            public ByteChunk readFully(long offset, int length) {
                                return ByteChunk.copyOf(
                                        ByteBuffer.wrap(
                                                        identityBytes,
                                                        Math.toIntExact(offset),
                                                        length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Implements the close contract without releasing any resources. */
                            @Override
                            public void close() {}
                        };
        PreparationOutcome prepared =
                KernelResources.prepare(KernelSource.systemMap(identitySource));
        if (!(prepared instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException(
                    "unable to prepare provider identity source: " + prepared);
        try (PreparedResources owner = ready.resources()) {
            KernelResource input = owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.symbols().extract(request, input);
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed)
                return completed.report().producer();
            throw new IllegalStateException(
                    "unable to obtain provider build identity: " + describe(outcome));
        } catch (IOException failure) {
            throw new IllegalStateException("unable to close provider identity source", failure);
        }
    }

    /** Creates a provider attempt fixture with the expected terminal state. */
    private static ProviderAttempt providerAttempt() {
        return new ProviderAttempt(
                ProviderKind.BTF,
                ProviderTerminalState.NOT_APPLICABLE,
                new StableCode("provider.no_candidate"),
                producerIdentity(),
                List.of());
    }
}
