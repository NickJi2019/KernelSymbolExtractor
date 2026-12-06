package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults;
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayOutputStream;
import java.util.zip.GZIPOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import static org.junit.jupiter.api.Assertions.*;

final class KernelAnalyzerTest {
    private static AnalysisRequest objectRequest(FactQuery.InitializedObject... objects) {
        java.util.LinkedHashSet<FactQuery<?>> queries = new java.util.LinkedHashSet<>();
        for (FactQuery.InitializedObject object : objects) {
            queries.add(layoutQuery(object));
            queries.add(symbolQuery(object));
            queries.add(object);
        }
        return new AnalysisRequest(new ArrayList<>(queries));
    }

    private static FactQuery.StructLayout layoutQuery(FactQuery.InitializedObject object) {
        return FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
    }

    private static FactQuery.SymbolLookup symbolQuery(FactQuery.InitializedObject object) {
        return FactQuery.symbol(object.scope(), object.symbolName(), AddressSpace.TEXT_RELATIVE,
                object.verification());
    }

    @Test void inputAnalyzerProjectsOnlyCallerQueries() {
        FactQuery.TypeSize query = FactQuery.typeSize("task_struct",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(), List.of());
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome)).report();
        assertEquals(request, report.request());
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
    }

    @Test void sameKernelInputSourceUsesOneLeaseOnCallerThread() {
        FactQuery.TypeSize query = FactQuery.typeSize("task_struct",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        AtomicReference<Thread> openThread = new AtomicReference<>();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            openThread.set(Thread.currentThread());
            byte[] bytes = new byte[16];
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        Thread caller = Thread.currentThread();
        var outcome = KernelExtractors.analyzer().analyze(request,
                KernelInput.rawBtf(source, BtfTarget.AARCH64_LE),
                KernelInput.rawBtf(source, BtfTarget.AARCH64_LE));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        assertSame(caller, openThread.get());
        assertEquals(1, ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report().attempts().size());
    }

    @Test void analyzerPlansHiddenObjectDependenciesAndReturnsCallerOnlyRequest() {
        var object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(object);
        byte[] invalidBoot = new byte[16];
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return invalidBoot.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(invalidBoot, Math.toIntExact(offset), length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };

        var outcome = KernelExtractors.analyzer().analyze(request,
                KernelInput.androidBoot(source, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome, () -> outcome instanceof ExtractionOutcome.Failed<?> f
                        ? f.stage() + ":" + f.failure().code().value() + ":" + f.failure().detailCode().value()
                        : outcome.toString())).report();
        assertEquals(request, report.request());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        var supporting = report.result(object).supportingFacts();
        assertEquals(List.of(layoutQuery(object), symbolQuery(object)),
                supporting.stream().map(SupportingFact::query).toList());
        assertFalse(request.queries().contains(layoutQuery(object)));
        assertFalse(request.queries().contains(symbolQuery(object)));
        assertTrue(supporting.stream().allMatch(item -> item.result() != null));
        assertEquals(List.of(FactKind.STRUCT_LAYOUT, FactKind.SYMBOL_LOOKUP),
                supporting.stream().map(item -> item.query().factKind()).toList());
    }

    @Test void externalProviderIsFilteredOnceForHiddenDependenciesBeforeObjectProjection() {
        var object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        var layout = layoutQuery(object);
        var symbol = symbolQuery(object);
        AnalysisRequest callerRequest = AnalysisRequest.of(object);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<AnalysisRequest> seen = new AtomicReference<>();
        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return query.equals(layout) || query.equals(symbol);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, String input) {
                calls.incrementAndGet();
                seen.set(request);
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        ArtifactSource invalidBoot = () -> new ArtifactSource.ReadLease() {
            private final byte[] bytes = new byte[16];
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() {}
        };

        var outcome = KernelExtractors.analyzer().analyze(callerRequest,
                List.of(KernelInput.androidBoot(invalidBoot, BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                List.of(new ProviderCall<>(provider, "external")));

        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome, () -> outcome instanceof ExtractionOutcome.Failed<?> f
                        ? f.stage() + ":" + f.failure().code().value() + ":" + f.failure().detailCode().value()
                        : outcome.toString())).report();
        assertEquals(1, calls.get());
        assertEquals(List.of(layout, symbol), seen.get().queries());
        assertEquals(callerRequest, report.request());
        assertTrue(report.attempts().stream().anyMatch(a -> a.kind() == ProviderKind.BTF
                && a.terminal() == ProviderTerminalState.FAILED));
        assertEquals(List.of(layout, symbol), report.result(object).supportingFacts().stream()
                .map(SupportingFact::query).toList());
    }

    @Test void analyzerAcceptsClosedHiddenDependencyWithDistinctProvenanceRootAndLeaf() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.SymbolLookup hidden = FactQuery.symbol(query.scope(), "init_task",
                AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzerTest.class.getClassLoader());
        var topAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var topSource = new SourceAttempt(query.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), topAttempt);
        var leafAttempt = new ProviderAttempt(ProviderKind.SYMBOL, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var leafSource = new SourceAttempt(hidden.scope(), SourceKind.ELF_VMLINUX, DetectedFormat.ELF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), leafAttempt);
        var rootAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var rootSource = new SourceAttempt(hidden.scope(), SourceKind.ANDROID_BOOT,
                DetectedFormat.ANDROID_BOOT, SourceState.READY,
                new StableCode("fixture.source_ready"), UInt64.fromBits(128), rootAttempt);
        assertNotSame(rootSource, leafSource);
        var location = new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(8)),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(40), UInt64.fromBits(8)),
                new ViewProvenance.SingleSourcePath(rootSource, leafSource, List.of(),
                        ViewTerminal.completed()), leafSource);
        var hiddenMethod = EvidenceMethod.forQuery(ProviderKind.SYMBOL, hidden);
        var hiddenEvidence = new CandidateEvidence(FactKind.SYMBOL_LOOKUP, hiddenMethod,
                leafSource, location, List.of());
        var hiddenValue = new FactValue.AddressValue(UInt64.fromBits(0x1000),
                AddressSpace.STATIC_VIRTUAL);
        var hiddenCandidate = new ValueCandidate<>(hiddenValue, VerificationLevel.SINGLE_SOURCE,
                true, List.of(hiddenEvidence));
        FactResult<FactValue.AddressValue> hiddenResult = new FactResult<>(FactState.VALUE, true,
                List.of(hiddenCandidate), List.of(), List.of());
        var dependencyLink = new DependencyLink(hidden, hiddenCandidate);
        var hiddenSupport = new SupportObservation(hidden, hiddenValue, hiddenMethod, location,
                leafSource, List.of(), java.util.Optional.of(dependencyLink));
        var topEvidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), topSource,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                List.of(hiddenSupport));
        var topValue = new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE);
        var topCandidate = new ValueCandidate<>(topValue, VerificationLevel.SINGLE_SOURCE,
                true, List.of(topEvidence));
        var topResult = new FactResult<>(FactState.VALUE, true, List.of(topCandidate), List.of(),
                List.of(), List.of(new SupportingFact<>(hidden, hiddenResult)));
        var providerReport = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, topResult)), List.of(topSource), topAttempt);
        assertTrue(providerReport.sources().stream().anyMatch(source -> source == rootSource));

        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) {
                return query.equals(candidate);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest ignored, String input) {
                return new ExtractionOutcome.Completed<>(providerReport);
            }
        };
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(),
                List.of(new ProviderCall<>(provider, "closed")));
        CombinedFactReport analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome)).report();
        assertEquals(request, analyzed.request());
        assertTrue(analyzed.sources().stream().anyMatch(source -> source == rootSource));
        var analyzedSupport = analyzed.result(query).candidates().get(0).evidence().get(0)
                .supports().get(0);
        var analyzedView = (EvidenceLocation.ViewAndLeaf) analyzedSupport.location();
        assertSame(rootSource, ((ViewProvenance.SingleSourcePath) analyzedView.provenance()).root());
        assertSame(leafSource, analyzedView.source());
    }

    @Test void providerReportRejectsUnreachableCrossSourceSupportReference() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize orphanQuery = FactQuery.typeSize("bar", policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        var producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var attempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var source = new SourceAttempt(query.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), attempt);
        var unrelatedProvider = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var unrelatedSource = new SourceAttempt(query.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), unrelatedProvider);
        var support = new SupportObservation(orphanQuery,
                new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                EvidenceMethod.forQuery(ProviderKind.BTF, orphanQuery),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                unrelatedSource, List.of());
        var evidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), source,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(16), UInt64.fromBits(4)),
                List.of(support));
        var candidate = new ValueCandidate<>(
                new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        var result = new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        assertThrows(ModelConstructionException.class, () -> new ProviderFactReport(request, producer,
                ProviderKind.BTF, List.of(new FactEntry<>(query, result)), List.of(source), attempt));
    }

    @Test void observationBatchRejectsOrphanSupportSourcesAndUnclosedDependencyProvenance() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize hidden = FactQuery.typeSize("bar", policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        var producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var localAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var localSource = new SourceAttempt(query.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), localAttempt);
        var orphanAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var orphanSource = new SourceAttempt(hidden.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), orphanAttempt);
        var hiddenMethod = EvidenceMethod.forQuery(ProviderKind.BTF, hidden);
        var orphanSupport = new SupportObservation(hidden,
                new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE), hiddenMethod,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                orphanSource, List.of());
        var localEvidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), localSource,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(16), UInt64.fromBits(4)),
                List.of(orphanSupport));
        var candidate = new ValueCandidate<>(new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(localEvidence));
        var result = new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        List<FactEntry<?>> entries = List.of(new FactEntry<>(query, result));
        assertThrows(IllegalArgumentException.class, () -> new ObservationBatch(request, producer,
                ProviderKind.BTF, entries, List.of(localAttempt), List.of(localSource)));

        var orphanRootAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var orphanRoot = new SourceAttempt(query.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), orphanRootAttempt);
        var orphanRootProvenance = new ViewProvenance.SingleSourcePath(orphanRoot, localSource, List.of(),
                ViewTerminal.completed());
        var orphanRootLocation = new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(48), UInt64.fromBits(4)),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(16), UInt64.fromBits(4)),
                orphanRootProvenance, localSource);
        var orphanRootEvidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), localSource, orphanRootLocation, List.of());
        var orphanRootCandidate = new ValueCandidate<>(
                new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(orphanRootEvidence));
        var orphanRootResult = new FactResult<>(FactState.VALUE, true,
                List.of(orphanRootCandidate), List.of(), List.of());
        IllegalArgumentException orphanRootFailure = assertThrows(IllegalArgumentException.class,
                () -> new ObservationBatch(request, producer, ProviderKind.BTF,
                        List.of(new FactEntry<>(query, orphanRootResult)), List.of(localAttempt), List.of(localSource)));
        assertEquals("orphan view provenance source", orphanRootFailure.getMessage());

        var linkedAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var linkedSource = new SourceAttempt(hidden.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, new StableCode("fixture.source_ready"), UInt64.fromBits(64), linkedAttempt);
        var linkedOrphanRootAttempt = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.provider_completed"), producer, List.of());
        var linkedOrphanRoot = new SourceAttempt(hidden.scope(), SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, SourceState.READY, new StableCode("fixture.source_ready"),
                UInt64.fromBits(64), linkedOrphanRootAttempt);
        var linkedOrphanProvenance = new ViewProvenance.SingleSourcePath(linkedOrphanRoot,
                linkedSource, List.of(), ViewTerminal.completed());
        var linkedOrphanLocation = new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(4)),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(20), UInt64.fromBits(4)),
                linkedOrphanProvenance, linkedSource);
        var linkedEvidence = new CandidateEvidence(FactKind.TYPE_SIZE, hiddenMethod, linkedSource,
                linkedOrphanLocation, List.of());
        var linkedCandidate = new ValueCandidate<>(new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(linkedEvidence));
        var link = new DependencyLink(hidden, linkedCandidate);
        var linkedSupport = new SupportObservation(hidden, linkedCandidate.value(), hiddenMethod,
                linkedEvidence.location(), linkedSource, linkedEvidence.supports(), java.util.Optional.of(link));
        var linkedLocalEvidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), localSource,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(40), UInt64.fromBits(4)),
                List.of(linkedSupport));
        var linkedLocalCandidate = new ValueCandidate<>(new FactValue.OffsetValue(UInt64.fromBits(12), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(linkedLocalEvidence));
        var authorizedHiddenEvidence = new CandidateEvidence(FactKind.TYPE_SIZE, hiddenMethod,
                linkedSource, new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(4)),
                List.of());
        var authorizedHiddenCandidate = new ValueCandidate<>(linkedCandidate.value(),
                VerificationLevel.SINGLE_SOURCE, true, List.of(authorizedHiddenEvidence));
        FactResult<FactValue.OffsetValue> linkedFactResult = new FactResult<>(FactState.VALUE, true,
                List.of(authorizedHiddenCandidate), List.of(), List.of());
        var linkedResult = new FactResult<>(FactState.VALUE, true, List.of(linkedLocalCandidate), List.of(),
                List.of(), List.of(new SupportingFact<>(hidden, linkedFactResult)));
        IllegalArgumentException linkedFailure = assertThrows(IllegalArgumentException.class,
                () -> new ObservationBatch(request, producer, ProviderKind.BTF,
                        List.of(new FactEntry<>(query, linkedResult)), List.of(localAttempt), List.of(localSource)));
        assertEquals("orphan view provenance source", linkedFailure.getMessage());
    }

    @Test void observationBatchRejectsEqualButNonRequestEntryAndUnclosedAttemptIdentity() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize requested = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize equalButDistinct = FactQuery.typeSize("foo", policy);
        assertNotSame(requested, equalButDistinct);
        AnalysisRequest request = AnalysisRequest.of(requested);
        var producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        FactResult<FactValue> result = new FactResult<>(FactState.NO_CANDIDATE, false,
                List.of(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> new ObservationBatch(request, producer,
                ProviderKind.BTF, List.of(new FactEntry(equalButDistinct, result)), List.of(), List.of()));
    }

    @Test void analyzerRecomputesVerificationFromMergedCandidateEvidenceLikePublicMerge() {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(2);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzerTest.class.getClassLoader());
        ProviderFactReport first = typeSizeReport(request, producer, query,
                EvidenceFamily.TYPE_INFO, "fixture.btf.type_size");
        ProviderFactReport second = typeSizeReport(request, producer, query,
                EvidenceFamily.SYMBOL_TABLE, "fixture.independent.type_size");

        CombinedFactReport singleSource = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.merge(request, List.of(first))).report();
        assertFalse(singleSource.result(query).candidates().get(0).policySatisfied());
        CombinedFactReport analyzerSingle = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.analyzer().analyze(request, List.of(),
                        List.of(providerCall(query, first)))).report();
        assertFalse(analyzerSingle.result(query).candidates().get(0).policySatisfied());

        CombinedFactReport publicMerged = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.merge(request, List.of(first, second))).report();
        CombinedFactReport analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.analyzer().analyze(request, List.of(),
                        List.of(providerCall(query, first), providerCall(query, second)))).report();
        assertEquals(1, publicMerged.result(query).candidates().size());
        assertEquals(1, analyzed.result(query).candidates().size());
        assertEquals(publicMerged.result(query).candidates().get(0).policySatisfied(),
                analyzed.result(query).candidates().get(0).policySatisfied());
        assertTrue(analyzed.result(query).candidates().get(0).policySatisfied());
        assertEquals(publicMerged.result(query).candidates().get(0).evidence().stream()
                        .map(CandidateEvidence::family).sorted().toList(),
                analyzed.result(query).candidates().get(0).evidence().stream()
                        .map(CandidateEvidence::family).sorted().toList());
    }

    @Test void syntheticLayoutConflictMakesObjectConflictWithoutOpeningAnImage() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        var layout = layoutQuery(object);
        var producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        KernelEvidenceProvider<String> first = layoutProvider(layout, producer, UInt64.fromBits(64));
        KernelEvidenceProvider<String> second = layoutProvider(layout, producer, UInt64.fromBits(72));
        var outcome = KernelExtractors.analyzer().analyze(AnalysisRequest.of(object), List.of(),
                List.of(new ProviderCall<>(first, "first"), new ProviderCall<>(second, "second")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome)).report();
        assertEquals(FactState.CONFLICT, report.result(object).state());
        assertEquals(FactState.CONFLICT, report.result(object).supportingFacts().stream()
                .filter(support -> support.query().equals(layout)).findFirst().orElseThrow()
                .result().state());
        assertFalse(report.result(object).complete());
        assertTrue(report.result(object).supportingFacts().stream()
                .anyMatch(support -> support.query().equals(layout)));
    }

    private static KernelEvidenceProvider<String> layoutProvider(FactQuery.StructLayout query,
            ExtractorBuildIdentity producer, UInt64 byteSize) {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) {
                return query.equals(candidate);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request,
                    String input) {
                return new ExtractionOutcome.Completed<>(EngineFactReportFixtures.report(request,
                        producer, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                        candidate -> candidate.equals(query) ? new FactValue.StructLayoutValue(
                                new LayoutType.StructType("cred", byteSize, List.of())) : null));
            }
        };
    }

    @Test void builtInRootSourceContractsFailAtCoordinationAndEmptyImageRemainsLocal() {
        var sizeQuery = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest btfRequest = AnalysisRequest.of(sizeQuery);
        ArtifactSource badSize = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { throw new IllegalStateException("bad size"); }
            @Override public ByteChunk readFully(long offset, int length) { throw new AssertionError(); }
            @Override public void close() {}
        };
        var badSizeOutcome = KernelExtractors.analyzer().analyze(btfRequest,
                KernelInput.rawBtf(badSize, BtfTarget.AARCH64_LE));
        assertInstanceOf(ExtractionOutcome.Failed.class, badSizeOutcome);
        assertEquals(FailureStage.COORDINATION,
                ((ExtractionOutcome.Failed<CombinedFactReport>) badSizeOutcome).stage());
        assertEquals("input.source_contract", ((ExtractionOutcome.Failed<CombinedFactReport>)
                badSizeOutcome).failure().detailCode().value());

        ArtifactSource shortRead = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 64; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.allocate(Math.max(1, length - 1)));
            }
            @Override public void close() {}
        };
        var shortReadOutcome = KernelExtractors.analyzer().analyze(btfRequest,
                KernelInput.rawBtf(shortRead, BtfTarget.AARCH64_LE));
        assertInstanceOf(ExtractionOutcome.Failed.class, shortReadOutcome);
        assertEquals("input.source_contract", ((ExtractionOutcome.Failed<CombinedFactReport>)
                shortReadOutcome).failure().detailCode().value());

        var symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        var empty = KernelExtractors.analyzer().analyze(AnalysisRequest.of(symbol),
                KernelInput.arm64Image(() -> new ArtifactSource.ReadLease() {
                    @Override public long size() { return 0; }
                    @Override public ByteChunk readFully(long offset, int length) { throw new AssertionError(); }
                    @Override public void close() {}
                }, BtfTarget.AARCH64_LE));
        CombinedFactReport emptyReport = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, empty)).report();
        assertTrue(emptyReport.sources().stream().anyMatch(source -> source.state() == SourceState.EMPTY));
        assertEquals(FactState.NO_CANDIDATE, emptyReport.result(symbol).state());
    }

    @Test void builtInRootOpenFailureIsLocalButCloseFailureDominatesAsCleanup() {
        var query = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ArtifactSource openFailure = () -> { throw new java.io.IOException("unavailable"); };
        var opened = KernelExtractors.analyzer().analyze(request,
                KernelInput.rawBtf(openFailure, BtfTarget.AARCH64_LE));
        CombinedFactReport local = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, opened)).report();
        assertTrue(local.sources().stream().anyMatch(source -> source.state() == SourceState.READ_FAILED));
        assertFalse(local.result(query).complete());

        AtomicInteger closes = new AtomicInteger();
        ArtifactSource closeFailure = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 0; }
            @Override public ByteChunk readFully(long offset, int length) { throw new AssertionError(); }
            @Override public void close() throws java.io.IOException {
                closes.incrementAndGet();
                throw new java.io.IOException("cleanup failure");
            }
        };
        var closed = KernelExtractors.analyzer().analyze(request,
                KernelInput.rawBtf(closeFailure, BtfTarget.AARCH64_LE));
        assertInstanceOf(ExtractionOutcome.Failed.class, closed);
        assertEquals(FailureStage.CLEANUP,
                ((ExtractionOutcome.Failed<CombinedFactReport>) closed).stage());
        assertEquals(1, closes.get());
    }

    @Test void analyzerScratchFailureIsTopLevelResourceFailureAndClosesRoot() throws Exception {
        byte[] bootBytes = gzipBootWithValidImage();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource boot = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bootBytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bootBytes, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        var symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        var faults = new ScratchImageFaults() {
            @Override public void beforeCreate() { throw new InputFailed(new StableCode("scratch.create_failed")); }
        };
        var outcome = new KernelAnalyzer(faults).analyze(AnalysisRequest.of(symbol),
                KernelInput.androidBoot(boot, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        var failed = (ExtractionOutcome.Failed<CombinedFactReport>) outcome;
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.scratch_failed", failed.failure().detailCode().value());
        assertEquals(1, closes.get());
    }

    private static byte[] gzipBootWithValidImage() throws Exception {
        byte[] image = new byte[256];
        System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.length);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) { gzip.write(image); }
        byte[] payload = compressed.toByteArray();
        byte[] boot = new byte[4096 + payload.length];
        System.arraycopy("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, payload.length).putInt(20, 1580).putInt(40, 4);
        System.arraycopy(payload, 0, boot, 4096, payload.length);
        return boot;
    }

    private static ProviderCall<String> providerCall(FactQuery.TypeSize query,
            ProviderFactReport report) {
        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> candidate, String input) {
                return query.equals(candidate);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest ignored, String input) {
                return new ExtractionOutcome.Completed<>(report);
            }
        };
        return new ProviderCall<>(provider, "fixture");
    }

    private static ProviderFactReport typeSizeReport(AnalysisRequest request,
            ExtractorBuildIdentity producer, FactQuery.TypeSize query,
            EvidenceFamily family, String recipe) {
        ProviderAttempt attempt = new ProviderAttempt(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED, new StableCode("fixture.provider_completed"),
                producer, List.of());
        SourceAttempt source = new SourceAttempt(query.scope(), SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, SourceState.READY, new StableCode("fixture.source_ready"),
                UInt64.fromBits(64), attempt);
        EvidenceMethod method = new EvidenceMethod(ProviderKind.BTF, family,
                new StableCode(recipe), java.util.Set.of(FactKind.TYPE_SIZE));
        CandidateEvidence evidence = new CandidateEvidence(FactKind.TYPE_SIZE, method, source,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(16), UInt64.fromBits(4)),
                List.of());
        FactValue.OffsetValue value = new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE);
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(value,
                VerificationLevel.SINGLE_SOURCE, KernelExtractors.policySatisfied(query, List.of(evidence)),
                List.of(evidence));
        FactResult<FactValue.OffsetValue> result = new FactResult<>(FactState.VALUE, true,
                List.of(candidate), List.of(), List.of());
        return new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)), List.of(source), attempt);
    }

    @Test void failedApplicableProviderDoesNotContaminateUnsupportedFact() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize size = FactQuery.typeSize("foo", policy);
        FactQuery.SymbolLookup symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(size, symbol);
        KernelEvidenceProvider<String> failedSymbols = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return query instanceof FactQuery.SymbolLookup;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest ignored, String input) {
                return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                        new ExtractionFailure(new StableCode("resource.failed"),
                                new StableCode("resource.allocation_failed")));
            }
        };
        var outcome = KernelExtractors.analyzer().analyze(request,
                List.of(), List.of(new ProviderCall<>(failedSymbols, "symbols")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>)
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome)).report();
        assertEquals(FactState.NO_CANDIDATE, report.result(size).state());
        assertEquals(List.of(FactAttempt.State.NO_INPUT),
                report.result(size).attempts().stream().map(FactAttempt::state).toList());
        assertEquals(FactState.FAILED, report.result(symbol).state());
        assertEquals(List.of(FactAttempt.State.FAILED),
                report.result(symbol).attempts().stream().map(FactAttempt::state).toList());
    }

    private static ArtifactSource fileSource(Path path) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
    }

    @Test void analyzerMapsInputSnapshotAllocationFailureToResource() {
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("foo",
                new VerificationPolicy.RequireIndependentFamilies(1)));
        List<ProviderCall<?>> calls = new java.util.AbstractList<>() {
            @Override public ProviderCall<?> get(int index) {
                throw new OutOfMemoryError("controlled request snapshot allocation failure");
            }
            @Override public int size() { return 1; }
        };
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(), calls);
        var failed = assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value());
    }

    @Test void realA301ObjectDirectAndAnalyzerReturnSameFacts() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        AnalysisRequest request = objectRequest(object);
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                source, BtfTarget.AARCH64_LE)).material();
        var btf = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.btf()
                .extract(request, new BtfInput.Materials(List.of(material)))).report();
        var symbol = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.symbols()
                .extract(request, new SymbolInput.AndroidBoot(source))).report();
        var dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol))).report();
        var data = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.staticData()
                .extract(request, new StaticDataInput.AndroidBootWithFacts(source,
                        UInt64.fromBits(0), dependencies))).report();
        var direct = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol, data))).report();
        var analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.analyzer()
                .analyze(request, KernelInput.androidBoot(source, BtfTarget.AARCH64_LE,
                        UInt64.fromBits(0)))).report();
        assertTrue(direct.result(object).usable());
        assertEquals(176L, direct.result(object).candidates().get(0).value().value().byteSize().toBits());
        for (FactQuery<?> query : request.queries())
            assertEquals(direct.result(query), analyzed.result(query), query.toString());
        assertEquals(direct.attempts().size(), analyzed.attempts().size());
        assertEquals(direct.sources().size(), analyzed.sources().size());
        assertTrue(data.sources().stream().allMatch(sourceAttempt -> sourceAttempt.providerAttempt()
                == data.attempts().get(0)));
        assertTrue(data.result(object).candidates().get(0).evidence().stream()
                .allMatch(evidence -> evidence.source() == data.sources().get(0)));
    }

    @Test void realA301PartialObjectKeepsOtherObjectComplete() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var good = FactQuery.initializedObject("init_cred", "cred", policy);
        var missing = FactQuery.initializedObject("init_cred", "kse_missing_type", policy);
        AnalysisRequest request = objectRequest(good, missing);
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                source, BtfTarget.AARCH64_LE)).material();
        var outcome = KernelExtractors.analyzer().analyze(request,
                KernelInput.androidBoot(source, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome,
                () -> "Unexpected outcome: " + (outcome instanceof ExtractionOutcome.Rejected<?> r
                        ? r.failure().detailCode().value() : outcome));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.result(good).usable());
        assertEquals(FactState.NO_CANDIDATE, report.result(missing).state());
        assertFalse(report.result(missing).complete());
        assertEquals(SourceState.READY, report.sources().get(report.sources().size() - 1).state());
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().get(2).terminal());
    }

    @Test void conflictingRealLayoutsKeepCandidatesWithoutOpeningImage() {
        String bootText = System.getenv("KSE_TEST_BOOT_IMAGE");
        String elfText = System.getenv("KSE_TEST_ELF_VMLINUX");
        Assumptions.assumeTrue(bootText != null && elfText != null
                && Files.isRegularFile(Path.of(bootText)) && Files.isRegularFile(Path.of(elfText)));
        ArtifactSource boot = fileSource(Path.of(bootText));
        ArtifactSource elf = fileSource(Path.of(elfText));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        AnalysisRequest request = objectRequest(object);
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource forbiddenImage = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.analyzer()
                .analyze(request, List.of(KernelInput.androidBoot(boot, BtfTarget.AARCH64_LE,
                                UInt64.fromBits(0)),
                        KernelInput.vmlinux(elf, BtfTarget.AARCH64_LE)), List.of())).report();
        var layout = layoutQuery(object);
        assertEquals(FactState.CONFLICT, report.result(layout).state());
        assertTrue(report.result(layout).candidates().size() >= 2);
        assertEquals(FactState.CONFLICT, report.result(object).state());
        assertEquals(0, opens.get());
    }

    @Test void real510WithoutBtfKeepsSymbolAndDoesNotOpenImage() {
        String text = System.getenv("KSE_TEST_510_BOOT_IMAGE");
        Assumptions.assumeTrue(text != null && Files.isRegularFile(Path.of(text)));
        ArtifactSource boot = fileSource(Path.of(text));
        var object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = objectRequest(object);
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource forbidden = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var outcome = KernelExtractors.analyzer().analyze(request,
                KernelInput.androidBoot(boot, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.VALUE, report.result(symbolQuery(object)).state());
        assertEquals(FactAttempt.State.NO_INPUT,
                report.result(layoutQuery(object)).attempts().get(0).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(0, opens.get());
    }

    @Test void analyzerRejectsExternalProviderFactOutsideItsInputBoundCapability() {
        FactQuery.TypeSize supported = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery.TypeSize unsupported = FactQuery.typeSize("task_struct", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(supported, unsupported);
        ExtractorBuildIdentity producer = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:capability", "0.1.0", null, SourceTreeState.UNKNOWN);
        FactValue.OffsetValue forgedValue = new FactValue.OffsetValue(UInt64.fromBits(4096), OffsetBase.TYPE_SIZE);
        ProviderFactReport report = EngineFactReportFixtures.report(request, producer, ProviderKind.BTF,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                query -> query.equals(unsupported) ? forgedValue : null);
        KernelEvidenceProvider<String> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return "only-cred".equals(input) && supported.equals(query);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest requested,
                    String input) { return new ExtractionOutcome.Completed<>(report); }
        };

        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request,
                List.of(), List.of(new ProviderCall<>(provider, "only-cred")));
        assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals(new StableCode("provider.report_capability_mismatch"),
                ((ExtractionOutcome.Rejected<CombinedFactReport>) outcome).failure().detailCode());
    }

    @Test void imageReadFailureInvalidatesEveryReadyObject() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource boot = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var first = FactQuery.initializedObject("init_cred", "cred", policy);
        var second = FactQuery.initializedObject("init_cred", "kse_missing_type", policy);
        AnalysisRequest request = objectRequest(first, second);
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                boot, BtfTarget.AARCH64_LE)).material();
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource brokenImage = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return 4096; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    throw new java.io.IOException("injected read failure");
                }
                @Override public void close() {}
            };
        };
        ProviderFactReport btfReport = ((ExtractionOutcome.Completed<ProviderFactReport>)
                KernelExtractors.btf().extract(request, new BtfInput.Materials(List.of(material)))).report();
        ProviderFactReport symbolReport = ((ExtractionOutcome.Completed<ProviderFactReport>)
                KernelExtractors.symbols().extract(request, new SymbolInput.AndroidBoot(boot))).report();
        CombinedFactReport dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.merge(request, List.of(btfReport, symbolReport))).report();
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(), List.of(
                new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                new ProviderCall<>(KernelExtractors.staticData(),
                        new StaticDataInput.AndroidBootWithFacts(brokenImage, UInt64.fromBits(0), dependencies))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(1, opens.get());
        assertEquals(SourceState.READ_FAILED, report.sources().get(report.sources().size() - 1).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(first).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(second).state());
        assertFalse(report.result(first).complete());
        assertFalse(report.result(second).complete());
    }

    @Test void externalStaticProviderExceptionHasNoPartialReport() {
        var object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = objectRequest(object);
        KernelEvidenceProvider<StaticDataInput> broken = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
            @Override public boolean supports(FactQuery<?> query, StaticDataInput input) {
                return query instanceof FactQuery.InitializedObject;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest query, StaticDataInput input) {
                throw new IllegalStateException("injected provider failure");
            }
        };
        ArtifactSource forbidden = () -> { throw new AssertionError("image must not open"); };
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzerTest.class.getClassLoader());
        CombinedFactReport dependencies = CombinedFactReport.merge(request, producer, List.of());
        var result = KernelExtractors.analyzer().analyze(request, List.of(), List.of(new ProviderCall<>(broken,
                new StaticDataInput.AndroidBootWithFacts(forbidden, UInt64.fromBits(0), dependencies))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) result).report();
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(0).terminal());
        assertTrue(report.sources().isEmpty());
    }
    private static AnalysisRequest request() {
        return AnalysisRequest.of(memberQuery());
    }

    private static FactQuery.MemberOffset memberQuery() {
        return FactQuery.memberOffset("cred", List.of("usage"),
                new VerificationPolicy.RequireIndependentFamilies(1));
    }

    @Test void emptyProviderSelectionHasExplicitNoInputResult() {
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer()
                .analyze(request(), List.of(), List.of());
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.attempts().isEmpty());
        assertEquals(FactState.NO_CANDIDATE, report.result(memberQuery()).state());
        assertEquals(1, report.result(memberQuery()).attempts().size());
        assertEquals(FactAttempt.State.NO_INPUT, report.result(memberQuery()).attempts().get(0).state());
        assertFalse(report.result(memberQuery()).usable());
    }

    @Test void failedProviderCallsRemainOrderedObservations() {
        KernelEvidenceProvider<String> unavailable = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return query instanceof FactQuery.MemberOffset;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request(),
                List.of(), List.of(new ProviderCall<>(unavailable, "first"),
                        new ProviderCall<>(unavailable, "second")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(2, report.attempts().size());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(0).terminal());
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(1).terminal());
        assertEquals(FactState.FAILED, report.result(memberQuery()).state());
    }

    @Test void callsSharingOneSourceAreSerialized() {
        ArtifactSource source = () -> { throw new AssertionError("mock source must not open"); };
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        KernelEvidenceProvider<SymbolInput> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public boolean supports(FactQuery<?> query, SymbolInput input) {
                return query instanceof FactQuery.SymbolLookup || query instanceof FactQuery.SymbolNeighbor;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                int current = active.incrementAndGet();
                maximum.accumulateAndGet(current, Math::max);
                active.decrementAndGet();
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        var calls = List.of(new ProviderCall<>(provider, new SymbolInput.SystemMap(source)),
                new ProviderCall<>(provider, new SymbolInput.ProcKallsyms(source)));
        AnalysisRequest symbolRequest = AnalysisRequest.of(FactQuery.symbol("init_cred",
                AddressSpace.TEXT_RELATIVE, new VerificationPolicy.RequireIndependentFamilies(1)));
        assertInstanceOf(ExtractionOutcome.Completed.class,
                KernelExtractors.analyzer().analyze(symbolRequest, List.of(), calls));
        assertEquals(1, maximum.get());
    }

    @Test void rawBtfAndSymbolCallsSharingOneSourceHaveSequentialLeases() throws Exception {
        byte[] btf = tinyBtf();
        byte[] systemMap = "ffffffc000000000 T _text\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstRead = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        CountDownLatch secondOpen = new CountDownLatch(1);
        ArtifactSource source = () -> {
            int ordinal = opens.incrementAndGet();
            if (ordinal == 2) secondOpen.countDown();
            byte[] bytes = ordinal == 1 ? btf : systemMap;
            events.add("open:" + ordinal);
            int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (ordinal == 1) {
                        firstRead.countDown();
                        try { releaseRead.await(); }
                        catch (InterruptedException stopped) {
                            Thread.currentThread().interrupt();
                            throw new java.io.IOException(stopped);
                        }
                    }
                    if (offset < 0 || length < 1 || offset > bytes.length
                            || length > bytes.length - offset)
                        throw new java.io.IOException("range");
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() {
                    events.add("close:" + ordinal);
                    active.decrementAndGet();
                }
            };
        };
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var offsetQuery = FactQuery.memberOffset("foo", List.of("bar"), policy);
        var textQuery = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(offsetQuery, textQuery);
        var calls = List.of(
                new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.SystemMap(source)));
        AtomicReference<ExtractionOutcome<CombinedFactReport>> result = new AtomicReference<>();
        Thread runner = new Thread(() -> result.set(KernelExtractors.analyzer().analyze(request, List.of(), calls)));
        runner.start();
        try {
            assertTrue(firstRead.await(5, TimeUnit.SECONDS), "first source lease did not read");
            assertFalse(secondOpen.await(300, TimeUnit.MILLISECONDS),
                    "analyzer opened the shared source before the first lease closed");
        } finally {
            releaseRead.countDown();
            runner.join(5_000);
        }
        assertFalse(runner.isAlive(), "analyzer worker did not finish");
        assertInstanceOf(ExtractionOutcome.Completed.class, result.get());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) result.get()).report();
        assertEquals(List.of("open:1", "close:1", "open:2", "close:2"), events);
        assertEquals(1, maximum.get());
        assertEquals(2, report.attempts().size());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertSame(report.attempts().get(0), report.sources().get(0).providerAttempt());
        assertSame(report.attempts().get(1), report.sources().get(1).providerAttempt());
        assertEquals(SourceState.READY, report.sources().get(0).state());
        assertEquals(SourceState.READY, report.sources().get(1).state());
        assertTrue(report.result(offsetQuery).usable(), report.result(offsetQuery).toString());
        assertTrue(report.result(textQuery).usable());
    }

    @Test void externalProvidersCanDeclareSharedQueryCapabilities() {
        FactQuery.TypeSize query = FactQuery.typeSize("shared_type",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var btf = typedProvider(query, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        var external = typedProvider(query, ProviderKind.SYMBOL,
                SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT);
        assertTrue(btf.supports(query, "first"));
        assertTrue(external.supports(query, "second"));

        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request,
                List.of(), List.of(new ProviderCall<>(btf, "first"),
                        new ProviderCall<>(external, "second")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        ValueCandidate<FactValue.OffsetValue> candidate = report.result(query).candidates().get(0);
        assertEquals(VerificationLevel.CROSS_METHOD, candidate.evidenceLevel());
        assertEquals(2, candidate.evidence().size());
    }

    private static KernelEvidenceProvider<String> typedProvider(FactQuery.TypeSize query,
            ProviderKind kind, SourceKind sourceKind, DetectedFormat format) {
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzerTest.class.getClassLoader());
        FactValue.OffsetValue value = new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE);
        ProviderFactReport report = EngineFactReportFixtures.report(AnalysisRequest.of(query), producer,
                kind, sourceKind, format, candidateQuery -> candidateQuery.equals(query) ? value : null);
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return kind; }
            @Override public boolean supports(FactQuery<?> candidateQuery, String input) {
                return query.equals(candidateQuery);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest requested, String input) {
                return new ExtractionOutcome.Completed<>(report);
            }
        };
    }

    private static byte[] tinyBtf() {
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer output = ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        output.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        output.putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        output.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        output.putInt(5).putInt((4 << 24) | 1).putInt(16);
        output.putInt(9).putInt(1).putInt(32);
        output.put(strings);
        return output.array();
    }

    @Test void preexistingInterruptCancelsWithoutStartingProvider() {
        Thread.currentThread().interrupt();
        try {
            assertInstanceOf(ExtractionOutcome.Cancelled.class,
                    KernelExtractors.analyzer().analyze(request(), List.of(), List.of()));
        } finally {
            Thread.interrupted();
        }
    }

    @Test void compactSymbolAllocationFailureIsResourceAndCloseFailureWins() {
        var query = FactQuery.symbol("init_cred", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        for (boolean closeFails : List.of(false, true)) {
            AtomicInteger closes = new AtomicInteger();
            ArtifactSource source = () -> new ArtifactSource.ReadLease() {
                @Override public long size() { return 128; }
                @Override public ByteChunk readFully(long offset, int length) {
                    throw new OutOfMemoryError("controlled symbol allocation failure");
                }
                @Override public void close() throws java.io.IOException {
                    closes.incrementAndGet();
                    if (closeFails) throw new java.io.IOException("controlled lease close failure");
                }
            };

            ExtractionOutcome<ProviderFactReport> direct = KernelExtractors.symbols()
                    .extract(request, new SymbolInput.AndroidBoot(source));
            assertInstanceOf(ExtractionOutcome.Failed.class, direct);
            assertEquals(closeFails ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                    ((ExtractionOutcome.Failed<ProviderFactReport>) direct).stage());
            assertEquals(1, closes.get());

            AtomicInteger analyzerCloses = new AtomicInteger();
            ArtifactSource analyzerSource = () -> new ArtifactSource.ReadLease() {
                @Override public long size() { return 128; }
                @Override public ByteChunk readFully(long offset, int length) {
                    throw new OutOfMemoryError("controlled symbol allocation failure");
                }
                @Override public void close() throws java.io.IOException {
                    analyzerCloses.incrementAndGet();
                    if (closeFails) throw new java.io.IOException("controlled lease close failure");
                }
            };
            ExtractionOutcome<CombinedFactReport> analyzed = KernelExtractors.analyzer().analyze(
                    request, List.of(), List.of(new ProviderCall<>(KernelExtractors.symbols(),
                            new SymbolInput.AndroidBoot(analyzerSource))));
            if (closeFails) {
                assertInstanceOf(ExtractionOutcome.Failed.class, analyzed);
                assertEquals(FailureStage.CLEANUP,
                        ((ExtractionOutcome.Failed<CombinedFactReport>) analyzed).stage());
            } else {
                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                ProviderAttempt stopped = report.attempts().get(0);
                assertEquals(ProviderTerminalState.FAILED, stopped.terminal());
                assertEquals("resource.allocation_failed", stopped.reason().value());
                assertEquals(FactState.FAILED, report.result(query).state());
                assertTrue(report.result(query).candidates().isEmpty());
                assertFalse(report.result(query).usable());
            }
            assertEquals(1, analyzerCloses.get());
        }
    }

    @Test void compactSymbolReadFailureIsSoftAndSourceContractFailureStopsAttempt() {
        var query = FactQuery.symbol("init_cred", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        for (boolean contractViolation : List.of(false, true)) {
            AtomicInteger directCloses = new AtomicInteger();
            ArtifactSource directSource = () -> new ArtifactSource.ReadLease() {
                @Override public long size() { return 128; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (!contractViolation) throw new java.io.IOException("controlled source read failure");
                    return ByteChunk.copyOf(ByteBuffer.wrap(new byte[length - 1]).asReadOnlyBuffer());
                }
                @Override public void close() { directCloses.incrementAndGet(); }
            };
            ExtractionOutcome<ProviderFactReport> direct = KernelExtractors.symbols()
                    .extract(request, new SymbolInput.AndroidBoot(directSource));

            AtomicInteger analyzerCloses = new AtomicInteger();
            ArtifactSource analyzerSource = () -> new ArtifactSource.ReadLease() {
                @Override public long size() { return 128; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (!contractViolation) throw new java.io.IOException("controlled source read failure");
                    return ByteChunk.copyOf(ByteBuffer.wrap(new byte[length - 1]).asReadOnlyBuffer());
                }
                @Override public void close() { analyzerCloses.incrementAndGet(); }
            };
            ExtractionOutcome<CombinedFactReport> analyzed = KernelExtractors.analyzer().analyze(
                    request, List.of(), List.of(new ProviderCall<>(KernelExtractors.symbols(),
                            new SymbolInput.AndroidBoot(analyzerSource))));

            if (contractViolation) {
                assertInstanceOf(ExtractionOutcome.Failed.class, direct);
                assertEquals(FailureStage.COORDINATION,
                        ((ExtractionOutcome.Failed<ProviderFactReport>) direct).stage());
                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                ProviderAttempt stopped = report.attempts().get(0);
                assertEquals(ProviderTerminalState.FAILED, stopped.terminal());
                assertEquals("input.source_contract", stopped.reason().value());
                assertTrue(report.sources().isEmpty());
                assertEquals(FactState.FAILED, report.result(query).state());
                assertTrue(report.result(query).candidates().isEmpty());
            } else {
                assertInstanceOf(ExtractionOutcome.Completed.class, direct);
                ProviderFactReport report = ((ExtractionOutcome.Completed<ProviderFactReport>) direct).report();
                assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
                assertEquals(ProviderTerminalState.NOT_APPLICABLE, report.attempts().get(0).terminal());
                assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
                assertFalse(report.result(query).complete());

                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport analyzedReport =
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                assertEquals(ProviderTerminalState.NOT_APPLICABLE, analyzedReport.attempts().get(0).terminal());
                assertEquals(SourceState.READ_FAILED, analyzedReport.sources().get(0).state());
                assertEquals(FactState.NO_CANDIDATE, analyzedReport.result(query).state());
                assertFalse(analyzedReport.result(query).complete());
            }
            assertEquals(1, directCloses.get());
            assertEquals(1, analyzerCloses.get());
        }
    }

    @Test void compactSymbolCancellationClosesDirectAndAnalyzerLeases() {
        var query = FactQuery.symbol("init_cred", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        AtomicInteger directCloses = new AtomicInteger();
        ArtifactSource directSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 128; }
            @Override public ByteChunk readFully(long offset, int length) {
                Thread.currentThread().interrupt();
                return ByteChunk.copyOf(ByteBuffer.allocate(length).asReadOnlyBuffer());
            }
            @Override public void close() { directCloses.incrementAndGet(); }
        };
        ExtractionOutcome<ProviderFactReport> direct;
        try {
            direct = KernelExtractors.symbols().extract(request,
                    new SymbolInput.AndroidBoot(directSource));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertInstanceOf(ExtractionOutcome.Cancelled.class, direct);
        assertEquals(1, directCloses.get());

        AtomicInteger analyzerCloses = new AtomicInteger();
        ArtifactSource analyzerSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 128; }
            @Override public ByteChunk readFully(long offset, int length) {
                Thread.currentThread().interrupt();
                return ByteChunk.copyOf(ByteBuffer.allocate(length).asReadOnlyBuffer());
            }
            @Override public void close() { analyzerCloses.incrementAndGet(); }
        };
        ExtractionOutcome<CombinedFactReport> analyzed = KernelExtractors.analyzer().analyze(
                request, List.of(), List.of(new ProviderCall<>(KernelExtractors.symbols(),
                        new SymbolInput.AndroidBoot(analyzerSource))));
        assertInstanceOf(ExtractionOutcome.Cancelled.class, analyzed);
        assertEquals(1, analyzerCloses.get());
    }

    @Test void providerCancellationAndCleanupFailureHaveNoPartialReport() {
        KernelEvidenceProvider<String> cancelled = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) { return query instanceof FactQuery.MemberOffset; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            }
        };
        assertInstanceOf(ExtractionOutcome.Cancelled.class,
                KernelExtractors.analyzer().analyze(request(), List.of(), List.of(new ProviderCall<>(cancelled, "input"))));
        KernelEvidenceProvider<String> cleanupFailed = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) { return query instanceof FactQuery.MemberOffset; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Failed<>(FailureStage.CLEANUP,
                        new ExtractionFailure(new StableCode("cleanup.failed"),
                                new StableCode("cleanup.test")));
            }
        };
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request(),
                List.of(), List.of(new ProviderCall<>(cleanupFailed, "input")));
        assertEquals(FailureStage.CLEANUP, ((ExtractionOutcome.Failed<CombinedFactReport>) outcome).stage());
    }
}
