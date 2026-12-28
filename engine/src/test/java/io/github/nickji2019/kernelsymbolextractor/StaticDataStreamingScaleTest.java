/*
 * Tests static-data streaming behavior, resource ownership, and range validation at scale.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits;
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata.StaticDataExtractionCoordinator;
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises prepared static-data decoding and validation fixtures. */
final class StaticDataStreamingScaleTest {
    private static final long PAYLOAD_SIZE = 600L * 1024 * 1024;
    private static final long IMAGE_OFFSET = 2L * 1024 * 1024;
    private static final long OBJECT_SIZE = 1_048_577L;
    private static final ExtractorBuildIdentity PRODUCER =
            BuildIdentityProvider.INSTANCE.current(
                    StaticDataStreamingScaleTest.class.getClassLoader());

    /** Builds an object query for the requested symbol and type names. */
    private static AnalysisRequest objectRequest(String symbol, String type) {
        FactQuery.InitializedObject object =
                FactQuery.initializedObject(
                        symbol, type, new VerificationPolicy.RequireIndependentFamilies(1));
        return new AnalysisRequest(
                List.of(
                        FactQuery.structLayout(object.scope(), type, object.verification()),
                        FactQuery.symbol(
                                object.scope(),
                                symbol,
                                AddressSpace.TEXT_RELATIVE,
                                object.verification()),
                        object));
    }

    /** Builds dependency evidence using the supplied fact-value mapping. */
    private static ProviderFactReport policyDependencyReport(
            AnalysisRequest request,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            java.util.function.Function<FactQuery<?>, FactValue> valueFor) {
        ProviderAttempt provider =
                new ProviderAttempt(
                        kind,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        PRODUCER,
                        List.of());
        SourceAttempt source =
                new SourceAttempt(
                        FactScope.kernelImage(),
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(256),
                        provider);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            FactValue value = valueFor.apply(query);
            if (value == null) {
                entries.add(unsupportedEntry(query));
                continue;
            }
            entries.add(policyCandidateEntry(query, value, source, kind));
        }
        return new ProviderFactReport(request, PRODUCER, kind, entries, List.of(source), provider);
    }

    /** Builds a candidate dependency entry with its source and provider provenance. */
    private static <T extends FactValue> FactEntry<T> policyCandidateEntry(
            FactQuery<T> query, FactValue value, SourceAttempt source, ProviderKind kind) {
        T typed = query.valueClass().cast(value);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        EvidenceMethod.forQuery(kind, query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(16), UInt64.fromBits(4)),
                        List.of());
        VerificationPolicy verification =
                query instanceof FactQuery.StructLayout layout
                        ? layout.verification()
                        : ((FactQuery.SymbolLookup) query).verification();
        boolean singleSatisfies =
                verification instanceof VerificationPolicy.RequireIndependentFamilies policy
                        && policy.minimum() == 1;
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        typed, VerificationLevel.SINGLE_SOURCE, singleSatisfies, List.of(evidence));
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
    }

    /** Builds scoped image and module dependency evidence for static-data requests. */
    private static ProviderFactReport scopedDependencyReport(
            AnalysisRequest request,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            FactQuery<?> imageQuery,
            FactValue imageValue,
            FactQuery<?> moduleQuery,
            List<? extends FactValue> moduleValues) {
        ProviderAttempt attempt =
                new ProviderAttempt(
                        kind,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        PRODUCER,
                        List.of());
        SourceAttempt imageSource =
                new SourceAttempt(
                        imageQuery.scope(),
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(256),
                        attempt);
        SourceAttempt moduleSource =
                new SourceAttempt(
                        moduleQuery.scope(),
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(256),
                        attempt);
        ArrayList<SourceAttempt> sources = new ArrayList<>(List.of(imageSource, moduleSource));
        ArrayList<FactEntry<?>> entries = new ArrayList<>(request.queries().size());
        for (FactQuery<?> query : request.queries()) {
            if (query.equals(imageQuery))
                entries.add(candidateEntry(query, imageValue, imageSource));
            else if (query.equals(moduleQuery)) {
                if (moduleValues.isEmpty())
                    entries.add(unavailableEntry(moduleQuery, moduleSource));
                else
                    entries.add(
                            candidateValuesEntry(
                                    moduleQuery,
                                    moduleValues,
                                    moduleSource,
                                    sourceKind,
                                    format,
                                    attempt,
                                    sources));
            } else entries.add(unsupportedEntry(query));
        }
        return new ProviderFactReport(request, PRODUCER, kind, entries, sources, attempt);
    }

    /** Builds an unavailable dependency entry with its source attempt. */
    private static <T extends FactValue> FactEntry<T> unavailableEntry(
            FactQuery<T> query, SourceAttempt source) {
        FactAttempt missing =
                new FactAttempt.FromSource(
                        query,
                        source,
                        FactAttempt.State.UNAVAILABLE,
                        new StableCode("fixture.dependency_missing"));
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.NO_CANDIDATE, false, List.of(), List.of(missing), List.of()));
    }

    /** Builds a dependency entry containing multiple candidate values and their provenance. */
    private static <T extends FactValue> FactEntry<T> candidateValuesEntry(
            FactQuery<T> query,
            List<? extends FactValue> values,
            SourceAttempt firstSource,
            SourceKind sourceKind,
            DetectedFormat format,
            ProviderAttempt attempt,
            List<SourceAttempt> allSources) {
        ArrayList<ValueCandidate<T>> candidates = new ArrayList<>();
        for (FactValue value : values) {
            SourceAttempt source = firstSource;
            if (!candidates.isEmpty()) {
                source =
                        new SourceAttempt(
                                query.scope(),
                                sourceKind,
                                format,
                                SourceState.READY,
                                new StableCode("fixture.source_ready"),
                                UInt64.fromBits(257 + candidates.size()),
                                attempt);
                allSources.add(source);
            }
            candidates.add(candidateFor(query, value, source));
        }
        FactState state = candidates.size() == 1 ? FactState.VALUE : FactState.CONFLICT;
        return new FactEntry<>(
                query,
                new FactResult<>(
                        state, state == FactState.VALUE, candidates, List.of(), List.of()));
    }

    /** Builds a single-value candidate dependency entry. */
    private static <T extends FactValue> FactEntry<T> candidateEntry(
            FactQuery<T> query, FactValue value, SourceAttempt source) {
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidateFor(query, value, source)),
                        List.of(),
                        List.of()));
    }

    /** Creates a typed value candidate for the supplied fact and source. */
    private static <T extends FactValue> ValueCandidate<T> candidateFor(
            FactQuery<T> query, FactValue value, SourceAttempt source) {
        T typedValue = query.valueClass().cast(value);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        query.factKind(),
                        EvidenceMethod.forQuery(source.providerAttempt().kind(), query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(16), UInt64.fromBits(4)),
                        List.of());
        return new ValueCandidate<>(
                typedValue, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
    }

    /** Checks that a rejected outcome has the expected detail code. */
    private static void assertRejectedDetail(ExtractionOutcome<?> outcome, String detail) {
        ExtractionOutcome.Rejected<?> rejected =
                assertInstanceOf(
                        ExtractionOutcome.Rejected.class, outcome, () -> outcomeText(outcome));
        assertEquals(detail, rejected.failure().detailCode().value());
    }

    /** Creates a synthetic prepared image with the requested read fault behavior. */
    private static SyntheticPreparedImage syntheticImage(
            byte[] bytes, PreparedResourcesAccess.ReadFaultKind faultKind) {
        return syntheticImage(bytes, faultKind, false);
    }

    /** Creates a synthetic image with optional allocation failure behavior. */
    private static SyntheticPreparedImage syntheticImage(
            byte[] bytes, PreparedResourcesAccess.ReadFaultKind faultKind, boolean outOfMemory) {
        ArtifactSource root = byteSource(bytes);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(
                                new ResourceAttempt(
                                        TestSources.borrow(root),
                                        SourceKind.ARM64_IMAGE,
                                        SourceState.READY,
                                        new StableCode("resource.ready"),
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(bytes.length),
                                        null)),
                        bytes.length,
                        (offset, length) -> {
                            if (outOfMemory && offset == 64L)
                                throw new OutOfMemoryError("injected prepared allocation");
                            if (faultKind != null && offset == 64L)
                                throw new UncheckedIOException(
                                        new PreparedResourcesAccess.ReadFault(
                                                faultKind,
                                                new IOException("injected prepared image fault")));
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        },
                        List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        TestSources.borrow(root),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        List.of(),
                        List.of(
                                new CoordinateMapping.Exact(
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(bytes.length))));
        Arm64Image image =
                PreparedResourcesAccess.addArm64Image(
                        owner,
                        origin,
                        bytes.length,
                        UInt64.fromBits(bytes.length),
                        Endianness.LITTLE,
                        0);
        return new SyntheticPreparedImage(owner, image);
    }

    /** Creates a converted-view synthetic image whose read fails. */
    private static SyntheticPreparedImage syntheticConvertedReadFaultImage(byte[] bytes)
            throws IOException {
        ArtifactSource root = compressedRawImageSource(bytes, false);
        long rootSize = sourceSize(root);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(
                                new ResourceAttempt(
                                        TestSources.borrow(root),
                                        SourceKind.ARM64_IMAGE,
                                        SourceState.READY,
                                        new StableCode("resource.ready"),
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(rootSize),
                                        null)),
                        rootSize,
                        (offset, length) -> {
                            if (offset == 64L)
                                throw new UncheckedIOException(
                                        new PreparedResourcesAccess.ReadFault(
                                                PreparedResourcesAccess.ReadFaultKind.READ,
                                                new IOException("converted read fault")));
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        },
                        List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        TestSources.borrow(root),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.GZIP,
                        UInt64.fromBits(0),
                        UInt64.fromBits(rootSize),
                        List.of(
                                new ArtifactConversionStep(
                                        ArtifactConversionOperation.GZIP_DECOMPRESS,
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(rootSize),
                                        DetectedFormat.ARM64_IMAGE,
                                        UInt64.fromBits(bytes.length))),
                        List.of(
                                new CoordinateMapping.ContainerRangeOnly(
                                        UInt64.fromBits(0), UInt64.fromBits(rootSize))));
        Arm64Image image =
                PreparedResourcesAccess.addArm64Image(
                        owner,
                        origin,
                        bytes.length,
                        UInt64.fromBits(bytes.length),
                        Endianness.LITTLE,
                        0);
        return new SyntheticPreparedImage(owner, image);
    }

    /** Checks prepared report validity against dependencies, image metadata, and range bounds. */
    private static boolean validPrepared(
            ProviderReport report,
            AnalysisRequest request,
            FactReport dependencies,
            Arm64Image image,
            long rootSize,
            UInt64 textImageOffset) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal
                .PreparedStaticDataReportValidator.validPreparedProvider(
                request, report, dependencies, image, rootSize, textImageOffset);
    }

    /** Checks prepared report validity using the image root size. */
    private static boolean validPrepared(
            ProviderReport report,
            AnalysisRequest request,
            FactReport dependencies,
            Arm64Image image,
            long rootSize) {
        return validPrepared(report, request, dependencies, image, rootSize, UInt64.fromBits(0));
    }

    /** Copies a provider report with a replacement terminal state. */
    private static ProviderReport withTerminal(
            ProviderReport report, ProviderTerminalState terminal) {
        return new ProviderReport(
                report.kind(),
                terminal,
                report.reasonCode(),
                report.producer(),
                report.diagnostics(),
                report.sources());
    }

    /** Copies a provider report with a replacement source report. */
    private static ProviderReport withSource(ProviderReport report, SourceReport source) {
        return new ProviderReport(
                report.kind(),
                report.terminal(),
                report.reasonCode(),
                report.producer(),
                report.diagnostics(),
                List.of(source));
    }

    /** Copies a source report while replacing its observations. */
    private static SourceReport cloneSource(
            SourceReport source, List<ProviderObservation> observations) {
        return new SourceReport(
                source.sourceKind(),
                source.detectedFormat(),
                source.state(),
                source.sourceByteCount(),
                source.reasonCode(),
                source.conversionSteps(),
                observations);
    }

    /** Builds dependency evidence with one sibling in the supplied state. */
    private static FactReport dependenciesWithSiblingState(
            AnalysisRequest request, FactQuery<?> badDependency, FactState state) {
        FactQuery.StructLayout goodLayout = (FactQuery.StructLayout) request.queries().get(0);
        FactQuery.StructLayout badLayout = (FactQuery.StructLayout) request.queries().get(1);
        FactQuery.SymbolLookup goodSymbol = (FactQuery.SymbolLookup) request.queries().get(2);
        FactQuery.SymbolLookup badSymbol = (FactQuery.SymbolLookup) request.queries().get(3);
        FactQuery<?> goodSibling = badDependency.equals(badLayout) ? goodLayout : goodSymbol;
        ProviderKind kind =
                badDependency instanceof FactQuery.StructLayout
                        ? ProviderKind.BTF
                        : ProviderKind.SYMBOL;
        SourceKind sourceKind =
                kind == ProviderKind.BTF ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
        DetectedFormat format =
                kind == ProviderKind.BTF ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
        ArrayList<ProviderFactReport> selectedReports = new ArrayList<>();
        if (state == FactState.CONFLICT) {
            selectedReports.add(
                    siblingDependencyReport(
                            request, kind, sourceKind, format, badDependency, goodSibling, false));
            selectedReports.add(
                    siblingDependencyReport(
                            request, kind, sourceKind, format, badDependency, goodSibling, true));
        } else if (state == FactState.INVALID || state == FactState.FAILED) {
            selectedReports.add(
                    failedDependencyReport(
                            request, kind, sourceKind, format, badDependency, state));
            selectedReports.add(
                    siblingDependencyReport(
                            request, kind, sourceKind, format, goodSibling, goodSibling, false));
        } else {
            selectedReports.add(
                    nonCandidateDependencyReport(
                            request, kind, sourceKind, format, badDependency, goodSibling));
        }
        FactQuery<?> otherGood = kind == ProviderKind.BTF ? goodSymbol : goodLayout;
        ProviderFactReport companion =
                siblingDependencyReport(
                        request,
                        kind == ProviderKind.BTF ? ProviderKind.SYMBOL : ProviderKind.BTF,
                        kind == ProviderKind.BTF ? SourceKind.SYSTEM_MAP : SourceKind.RAW_BTF,
                        kind == ProviderKind.BTF
                                ? DetectedFormat.SYMBOL_TEXT
                                : DetectedFormat.RAW_BTF,
                        otherGood,
                        otherGood,
                        false);
        selectedReports.add(companion);
        return CombinedFactReport.merge(request, PRODUCER, selectedReports);
    }

    /** Builds a provider report with a primary dependency and a usable sibling dependency. */
    private static ProviderFactReport siblingDependencyReport(
            AnalysisRequest request,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            FactQuery<?> primary,
            FactQuery<?> goodSibling,
            boolean alternate) {
        return EngineFactReportFixtures.report(
                request,
                PRODUCER,
                kind,
                sourceKind,
                format,
                UInt64.fromBits(256),
                query -> query.equals(primary) || query.equals(goodSibling),
                query -> {
                    if (query.equals(goodSibling)) return valueForDependency(query, 64, 1);
                    if (!query.equals(primary)) return null;
                    return valueForDependency(query, alternate ? 65 : 64, alternate ? 2 : 1);
                });
    }

    /** Builds dependency evidence where one query is non-candidate and a sibling is usable. */
    private static ProviderFactReport nonCandidateDependencyReport(
            AnalysisRequest request,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            FactQuery<?> nonCandidate,
            FactQuery<?> goodSibling) {
        return EngineFactReportFixtures.report(
                request,
                PRODUCER,
                kind,
                sourceKind,
                format,
                UInt64.fromBits(256),
                query -> query.equals(nonCandidate) || query.equals(goodSibling),
                query -> query.equals(goodSibling) ? valueForDependency(query, 64, 1) : null);
    }

    /** Creates the correctly typed value for an address or size dependency. */
    private static FactValue valueForDependency(FactQuery<?> query, long address, long size) {
        if (query instanceof FactQuery.StructLayout layout)
            return new FactValue.StructLayoutValue(
                    new LayoutType.StructType(
                            layout.typeName(),
                            UInt64.fromBits(size),
                            List.of(
                                    new LayoutMember(
                                            "byte",
                                            UInt64.fromBits(0),
                                            0,
                                            new LayoutType.IntegerType(8, false)))));
        if (query instanceof FactQuery.SymbolLookup symbol)
            return new FactValue.AddressValue(UInt64.fromBits(address), symbol.addressSpace());
        return null;
    }

    /** Looks up a query result in a report. */
    private static FactResult<?> resultFor(FactReport report, FactQuery<?> query) {
        if (query instanceof FactQuery.StructLayout layout) return report.result(layout);
        if (query instanceof FactQuery.SymbolLookup symbol) return report.result(symbol);
        throw new IllegalArgumentException("unexpected dependency query");
    }

    /** Builds a failed dependency report for the requested state. */
    private static ProviderFactReport failedDependencyReport(
            AnalysisRequest request,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format,
            FactQuery<?> target,
            FactState state) {
        ProviderAttempt provider =
                new ProviderAttempt(
                        kind,
                        ProviderTerminalState.FAILED,
                        new StableCode("fixture.dependency_failed"),
                        PRODUCER,
                        List.of());
        SourceAttempt source =
                new SourceAttempt(
                        target.scope(),
                        sourceKind,
                        format,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(256),
                        provider);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (!query.equals(target)) {
                entries.add(unsupportedEntry(query));
                continue;
            }
            FactAttempt.FromSource failed =
                    new FactAttempt.FromSource(
                            query,
                            source,
                            FactAttempt.State.FAILED,
                            new StableCode("fixture.dependency_failed"));
            List<StableCode> diagnostics =
                    state == FactState.INVALID
                            ? List.of(new StableCode("fixture.dependency_invalid"))
                            : List.of();
            entries.add(failedOrInvalidEntry(query, state, failed, diagnostics));
        }
        return new ProviderFactReport(request, PRODUCER, kind, entries, List.of(source), provider);
    }

    /** Builds dependency evidence with the target in the supplied state. */
    private static FactReport dependenciesWithState(
            AnalysisRequest request, FactQuery<?> target, FactState state) {
        FactQuery.StructLayout layout = (FactQuery.StructLayout) request.queries().get(0);
        FactQuery.SymbolLookup symbol = (FactQuery.SymbolLookup) request.queries().get(1);
        LayoutType.StructType layoutValue =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        FactValue.AddressValue symbolValue =
                new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE);
        if (state == FactState.CONFLICT) {
            FactQuery<?> other = target.equals(layout) ? symbol : layout;
            ProviderKind kind = target.equals(layout) ? ProviderKind.BTF : ProviderKind.SYMBOL;
            SourceKind sourceKind =
                    target.equals(layout) ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
            DetectedFormat format =
                    target.equals(layout) ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
            ProviderFactReport first =
                    EngineFactReportFixtures.report(
                            request,
                            PRODUCER,
                            kind,
                            sourceKind,
                            format,
                            UInt64.fromBits(256),
                            query -> query.equals(target),
                            query ->
                                    !query.equals(target)
                                            ? null
                                            : query.equals(layout)
                                                    ? new FactValue.StructLayoutValue(layoutValue)
                                                    : symbolValue);
            ProviderFactReport second =
                    EngineFactReportFixtures.report(
                            request,
                            PRODUCER,
                            kind,
                            sourceKind,
                            format,
                            UInt64.fromBits(256),
                            query -> query.equals(target),
                            query ->
                                    !query.equals(target)
                                            ? null
                                            : query.equals(layout)
                                                    ? new FactValue.StructLayoutValue(
                                                            new LayoutType.StructType(
                                                                    "small",
                                                                    UInt64.fromBits(2),
                                                                    layoutValue.members()))
                                                    : new FactValue.AddressValue(
                                                            UInt64.fromBits(65),
                                                            AddressSpace.TEXT_RELATIVE));
            ProviderFactReport otherReport =
                    EngineFactReportFixtures.report(
                            request,
                            PRODUCER,
                            target.equals(layout) ? ProviderKind.SYMBOL : ProviderKind.BTF,
                            target.equals(layout) ? SourceKind.SYSTEM_MAP : SourceKind.RAW_BTF,
                            target.equals(layout)
                                    ? DetectedFormat.SYMBOL_TEXT
                                    : DetectedFormat.RAW_BTF,
                            UInt64.fromBits(256),
                            query -> query.equals(other),
                            query ->
                                    !query.equals(other)
                                            ? null
                                            : query.equals(layout)
                                                    ? new FactValue.StructLayoutValue(layoutValue)
                                                    : symbolValue);
            return CombinedFactReport.merge(request, PRODUCER, List.of(first, second, otherReport));
        }

        ProviderFactReport selected;
        if (state == FactState.INVALID || state == FactState.FAILED) {
            ProviderKind kind = target.equals(layout) ? ProviderKind.BTF : ProviderKind.SYMBOL;
            SourceKind sourceKind =
                    target.equals(layout) ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
            DetectedFormat format =
                    target.equals(layout) ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
            ProviderAttempt provider =
                    new ProviderAttempt(
                            kind,
                            ProviderTerminalState.FAILED,
                            new StableCode("fixture.dependency_failed"),
                            PRODUCER,
                            List.of());
            SourceAttempt dependencySource =
                    new SourceAttempt(
                            target.scope(),
                            sourceKind,
                            format,
                            SourceState.READY,
                            new StableCode("fixture.source_ready"),
                            UInt64.fromBits(256),
                            provider);
            ArrayList<FactEntry<?>> entries = new ArrayList<>();
            for (FactQuery<?> query : request.queries()) {
                if (!query.equals(target)) {
                    entries.add(unsupportedEntry(query));
                    continue;
                }
                FactAttempt.FromSource attempt =
                        new FactAttempt.FromSource(
                                query,
                                dependencySource,
                                FactAttempt.State.FAILED,
                                new StableCode("fixture.dependency_failed"));
                List<StableCode> diagnostics =
                        state == FactState.INVALID
                                ? List.of(new StableCode("fixture.dependency_invalid"))
                                : List.of();
                entries.add(failedOrInvalidEntry(query, state, attempt, diagnostics));
            }
            selected =
                    new ProviderFactReport(
                            request, PRODUCER, kind, entries, List.of(dependencySource), provider);
        } else {
            ProviderKind kind = target.equals(layout) ? ProviderKind.BTF : ProviderKind.SYMBOL;
            SourceKind sourceKind =
                    target.equals(layout) ? SourceKind.RAW_BTF : SourceKind.SYSTEM_MAP;
            DetectedFormat format =
                    target.equals(layout) ? DetectedFormat.RAW_BTF : DetectedFormat.SYMBOL_TEXT;
            selected =
                    EngineFactReportFixtures.report(
                            request,
                            PRODUCER,
                            kind,
                            sourceKind,
                            format,
                            UInt64.fromBits(256),
                            query -> query.equals(target),
                            query -> null);
        }
        FactQuery<?> other = target.equals(layout) ? symbol : layout;
        ProviderKind otherKind = target.equals(layout) ? ProviderKind.SYMBOL : ProviderKind.BTF;
        SourceKind otherSourceKind =
                target.equals(layout) ? SourceKind.SYSTEM_MAP : SourceKind.RAW_BTF;
        DetectedFormat otherFormat =
                target.equals(layout) ? DetectedFormat.SYMBOL_TEXT : DetectedFormat.RAW_BTF;
        ProviderFactReport companion =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        otherKind,
                        otherSourceKind,
                        otherFormat,
                        UInt64.fromBits(256),
                        query -> query.equals(other),
                        query ->
                                query.equals(other)
                                        ? query.equals(layout)
                                                ? new FactValue.StructLayoutValue(layoutValue)
                                                : symbolValue
                                        : null);
        return CombinedFactReport.merge(request, PRODUCER, List.of(selected, companion));
    }

    /** Builds an unsupported fact entry for the query. */
    private static <T extends FactValue> FactEntry<T> unsupportedEntry(FactQuery<T> query) {
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
    }

    /** Builds a failed or invalid fact entry with its attempt and diagnostics. */
    private static <T extends FactValue> FactEntry<T> failedOrInvalidEntry(
            FactQuery<T> query,
            FactState state,
            FactAttempt attempt,
            List<StableCode> diagnostics) {
        return new FactEntry<>(
                query, new FactResult<>(state, false, List.of(), List.of(attempt), diagnostics));
    }

    /** Creates image bytes with a marker at the requested object position. */
    private static byte[] imageBytes(int length, int objectByte) {
        byte[] image = new byte[length];
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, length);
        image[64] = (byte) objectByte;
        return image;
    }

    /** Wraps bytes in a simple artifact source. */
    private static ArtifactSource byteSource(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the byte-array source length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads a range from the byte-array source. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Creates an image source that injects the named fault. */
    private static ArtifactSource faultingImageSource(byte[] bytes, String fault) {
        return faultingImageSource(
                bytes, fault, new AtomicInteger(), new AtomicInteger(), new ArrayList<>());
    }

    /** Creates a faulting source that tracks opens, closes, and read offsets. */
    private static ArtifactSource faultingImageSource(
            byte[] bytes,
            String fault,
            AtomicInteger opens,
            AtomicInteger closes,
            List<Long> offsets) {
        return () ->
                new ArtifactSource.ReadLease() {
                    {
                        opens.incrementAndGet();
                    }

                    /** Returns the faulting source length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads a range while applying the configured source fault. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        offsets.add(offset);
                        if (offset == 64) {
                            if (fault.equals("read")) throw new IOException("read fault");
                            if (fault.equals("denied"))
                                throw new java.nio.file.AccessDeniedException("denied");
                            if (fault.equals("security")) throw new SecurityException("denied");
                            return ModelSupport.copyBytes(ByteBuffer.allocate(0).asReadOnlyBuffer());
                        }
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Closes the faulting source and tracks closure. */
                    @Override
                    public void close() {
                        closes.incrementAndGet();
                    }
                };
    }

    /** Wraps image bytes as a raw boot source. */
    private static ArtifactSource rawBootSource(byte[] image) {
        return rawBootSource(image, 4);
    }

    /** Wraps image bytes as a raw boot source with an explicit version. */
    private static ArtifactSource rawBootSource(byte[] image, int version) {
        byte[] boot = new byte[4096 + image.length];
        System.arraycopy(
                "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, image.length)
                .putInt(20, 1580)
                .putInt(40, version);
        System.arraycopy(image, 0, boot, 4096, image.length);
        return byteSource(boot);
    }

    /** Checks that an outcome reports a source contract failure. */
    private static void assertSourceContractFailure(ExtractionOutcome<?> outcome) {
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome, () -> outcomeText(outcome));
        ExtractionOutcome.Failed<?> failed = (ExtractionOutcome.Failed<?>) outcome;
        assertEquals(FailureStage.COORDINATION, failed.stage());
        assertEquals("input.source_contract", failed.failure().detailCode().value());
    }

    /** Creates an injected input failure with a stable code. */
    private static InputFailed injected(String code) {
        return new InputFailed(new StableCode(code));
    }

    /** Checks the failure stage recorded by an extraction outcome. */
    private static void assertFailureStage(FailureStage expected, ExtractionOutcome<?> outcome) {
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome, () -> outcomeText(outcome));
        assertEquals(expected, ((ExtractionOutcome.Failed<?>) outcome).stage());
    }

    /** Creates a synthetic evidence provider for the supplied source and probe. */
    private static <I> KernelEvidenceProvider<I> provider(
            ProviderKind kind,
            ArtifactSource source,
            ProbeSpec probe,
            FactValue value,
            SourceKind sourceKind,
            DetectedFormat format) {
        return provider(kind, source, probe, value, sourceKind, format, PAYLOAD_SIZE + 4096L);
    }

    /** Creates a synthetic provider with an explicit source size. */
    private static <I> KernelEvidenceProvider<I> provider(
            ProviderKind kind,
            ArtifactSource source,
            ProbeSpec probe,
            FactValue value,
            SourceKind sourceKind,
            DetectedFormat format,
            long sourceSize) {
        return new KernelEvidenceProvider<>() {
            /** Returns the configured provider kind. */
            @Override
            public ProviderKind kind() {
                return kind;
            }

            /** Reports whether the configured probe matches the query and input. */
            @Override
            public boolean supports(FactQuery<?> query, I input) {
                return queryMatches(query, probe);
            }

            /** Extracts the configured candidate report for a matching query. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, I input) {
                return new ExtractionOutcome.Completed<>(
                        EngineFactReportFixtures.report(
                                request,
                                PRODUCER,
                                kind,
                                sourceKind,
                                format,
                                UInt64.fromBits(sourceSize),
                                query -> queryMatches(query, probe) && policyMinimum(query) == 1,
                                query ->
                                        queryMatches(query, probe) && policyMinimum(query) == 1
                                                ? value
                                                : null));
            }
        };
    }

    /** Returns the minimum policy threshold for the query type. */
    private static int policyMinimum(FactQuery<?> query) {
        VerificationPolicy policy;
        if (query instanceof FactQuery.StructLayout item) policy = item.verification();
        else if (query instanceof FactQuery.SymbolLookup item) policy = item.verification();
        else if (query instanceof FactQuery.InitializedObject item) policy = item.verification();
        else return 1;
        return policy instanceof VerificationPolicy.RequireIndependentFamilies families
                ? families.minimum()
                : ((VerificationPolicy.AllowIndependentRecipes) policy).minimum();
    }

    /** Checks whether a query matches the configured probe specification. */
    private static boolean queryMatches(FactQuery<?> query, ProbeSpec probe) {
        if (probe instanceof ProbeSpec.BtfStructLayout layout)
            return query instanceof FactQuery.StructLayout fact
                    && fact.typeName().equals(layout.typeName());
        if (probe instanceof ProbeSpec.SymbolAddress symbol)
            return query instanceof FactQuery.SymbolLookup fact
                    && fact.symbolName().equals(symbol.symbolName())
                    && fact.addressSpace() == symbol.requestedSpace();
        return false;
    }

    /** Formats an extraction outcome for assertion messages. */
    private static String outcomeText(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return "Rejected " + rejected.stage() + " " + rejected.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return "Failed " + failed.stage() + " " + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled)
            return "Cancelled " + cancelled.reason();
        return outcome.toString();
    }

    /** Creates a large synthetic boot source of the requested size. */
    private static ArtifactSource largeBootSource(long size) {
        AtomicInteger closes = new AtomicInteger();
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the large source size. */
                    @Override
                    public long size() {
                        return size;
                    }

                    /** Reads the requested large-source range. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        if (offset < 0 || length < 1 || offset > size || length > size - offset)
                            throw new IllegalArgumentException("range");
                        byte[] bytes = new byte[length];
                        if (offset == 0 && length >= 44) {
                            System.arraycopy(
                                    "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                                    0,
                                    bytes,
                                    0,
                                    8);
                            ByteBuffer.wrap(bytes)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .putInt(8, (int) PAYLOAD_SIZE)
                                    .putInt(20, 1580)
                                    .putInt(40, 4);
                        } else if (offset == 4096 && length >= 64) {
                            System.arraycopy(
                                    "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                                    0,
                                    bytes,
                                    56,
                                    4);
                            ByteBuffer.wrap(bytes)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .putLong(16, PAYLOAD_SIZE);
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                    }

                    /** Closes the large synthetic source. */
                    @Override
                    public void close() {
                        closes.incrementAndGet();
                    }
                };
    }

    /** Creates a compressed boot source with optional read or contract failure. */
    private static ArtifactSource compressedBootSource(boolean failRead, boolean contractFailure)
            throws IOException {
        return compressedBootSource(false, failRead, contractFailure);
    }

    /** Compresses a raw image using gzip or legacy LZ4 framing. */
    private static ArtifactSource compressedRawImageSource(byte[] image, boolean lz4)
            throws IOException {
        byte[] payload;
        if (lz4) {
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(new byte[] {2, 0x21, 0x4c, 0x18});
            ByteArrayOutputStream literalBlock = new ByteArrayOutputStream();
            literalBlock.write(0xf0);
            literalBlock.write(image.length - 15);
            literalBlock.write(image);
            byte[] encodedBlock = literalBlock.toByteArray();
            writeLittleEndianInt(frame, encodedBlock.length);
            frame.write(encodedBlock);
            writeLittleEndianInt(frame, 0);
            payload = frame.toByteArray();
        } else {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
                gzip.write(image);
            }
            payload = compressed.toByteArray();
            try (GZIPInputStream decoded = new GZIPInputStream(new ByteArrayInputStream(payload))) {
                assertArrayEquals(image, decoded.readAllBytes());
            }
        }
        return byteSource(payload);
    }

    /** Creates a compressed boot fixture using the selected codec. */
    private static ArtifactSource compressedBootSource(boolean lz4) throws IOException {
        return compressedBootSource(lz4, false, false);
    }

    /** Creates a compressed boot fixture with optional injected failures. */
    private static ArtifactSource compressedBootSource(
            boolean lz4, boolean failRead, boolean contractFailure) throws IOException {
        byte[] image = new byte[256];
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.length);
        byte[] payload;
        if (lz4) {
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(new byte[] {2, 0x21, 0x4c, 0x18});
            ByteArrayOutputStream literalBlock = new ByteArrayOutputStream();
            literalBlock.write(0xf0);
            literalBlock.write(image.length - 15);
            literalBlock.write(image);
            byte[] encodedBlock = literalBlock.toByteArray();
            writeLittleEndianInt(frame, encodedBlock.length);
            frame.write(encodedBlock);
            writeLittleEndianInt(frame, 0);
            payload = frame.toByteArray();
        } else {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
                gzip.write(image);
            }
            payload = compressed.toByteArray();
            try (GZIPInputStream decoded = new GZIPInputStream(new ByteArrayInputStream(payload))) {
                assertArrayEquals(image, decoded.readAllBytes());
            }
        }
        byte[] boot = new byte[4096 + payload.length];
        System.arraycopy(
                "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, payload.length)
                .putInt(20, 1580)
                .putInt(40, 4);
        System.arraycopy(payload, 0, boot, 4096, payload.length);
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the compressed fixture length. */
                    @Override
                    public long size() {
                        return boot.length;
                    }

                    /** Reads compressed source bytes and may inject the configured failure. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        if (failRead && offset == 4096) {
                            if (contractFailure) throw new IllegalStateException("source contract");
                            throw new IOException("source read");
                        }
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(boot, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Writes an integer in little-endian byte order. */
    private static void writeLittleEndianInt(ByteArrayOutputStream output, int value) {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
        output.write((value >>> 16) & 0xff);
        output.write((value >>> 24) & 0xff);
    }

    /** Returns the source's declared byte size. */
    private static long sourceSize(ArtifactSource source) throws IOException {
        try (ArtifactSource.ReadLease lease = source.openRead()) {
            return lease.size();
        }
    }

    /** Checks direct static-data facade behavior for images and mixed module input. */
    @Test
    void preparedStaticDataDirectFacadeUsesImageAndLeavesMixedModuleUnsupported() throws Exception {
        AnalysisRequest dependencyRequest = objectRequest("init_small", "small");
        FactQuery.InitializedObject imageObject =
                (FactQuery.InitializedObject) dependencyRequest.queries().get(2);
        FactQuery.InitializedObject moduleObject =
                FactQuery.initializedObject(
                        FactScope.kernelModule("sample"),
                        "init_small",
                        "small",
                        imageObject.verification());
        AnalysisRequest callerRequest = AnalysisRequest.of(moduleObject, imageObject);
        ArtifactSource source = compressedBootSource(false, false);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        dependencyRequest,
                                        TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(
                                        dependencyRequest, TestSources.symbolAndroidBoot(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        dependencyRequest, List.of(btfReport, symbolReport)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            callerRequest, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            FactResult<FactValue.InitializedObjectValue> imageResult = report.result(imageObject);
            assertEquals(FactState.VALUE, imageResult.state());
            FactValue.InitializedObjectValue objectValue = imageResult.candidates().get(0).value();
            MemberResult.Value member =
                    assertInstanceOf(
                            MemberResult.Value.class, objectValue.value().members().get(0).read());
            InitializedValue.IntegerValue byteValue =
                    assertInstanceOf(InitializedValue.IntegerValue.class, member.value());
            assertEquals(0, byteValue.bits().toBits());
            assertEquals(FactState.UNSUPPORTED, report.result(moduleObject).state());
            assertTrue(report.result(moduleObject).attempts().isEmpty());
            assertTrue(report.result(moduleObject).supportingFacts().isEmpty());
            assertEquals(
                    SourceState.READY,
                    report.sources().stream()
                            .filter(
                                    item ->
                                            item.providerAttempt().kind()
                                                    == ProviderKind.STATIC_DATA)
                            .findFirst()
                            .orElseThrow()
                            .state());

            ExtractionOutcome<ProviderFactReport> legacyStatic =
                    KernelExtractors.staticData()
                            .extract(
                                    dependencyRequest,
                                    TestSources.staticBoot(
                                            source, UInt64.fromBits(0), dependencies));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    legacyStatic,
                    () -> outcomeText(legacyStatic));
            FactReport invalidDependencies =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) legacyStatic).report();
            ExtractionOutcome<ProviderFactReport> invalid =
                    KernelExtractors.extractStaticData(
                            callerRequest, image, invalidDependencies, UInt64.fromBits(0));
            assertEquals(
                    "static.dependency_invalid",
                    ((ExtractionOutcome.Rejected<ProviderFactReport>) invalid)
                            .failure()
                            .detailCode()
                            .value());
        }
    }

    /** Checks that missing or conflicting module companion facts do not invalidate image data. */
    @Test
    void preparedStaticDataIgnoresMissingAndConflictingModuleCompanionFacts() throws Exception {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactScope imageScope = FactScope.kernelImage();
        FactScope moduleScope = FactScope.kernelModule("sample");
        FactQuery.StructLayout imageLayout = FactQuery.structLayout(imageScope, "small", policy);
        FactQuery.StructLayout moduleLayout = FactQuery.structLayout(moduleScope, "small", policy);
        FactQuery.SymbolLookup imageSymbol =
                FactQuery.symbol(imageScope, "init_small", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.SymbolLookup moduleSymbol =
                FactQuery.symbol(moduleScope, "init_small", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.InitializedObject moduleObject =
                FactQuery.initializedObject(moduleScope, "init_small", "small", policy);
        FactQuery.InitializedObject imageObject =
                FactQuery.initializedObject(imageScope, "init_small", "small", policy);
        AnalysisRequest dependencyRequest =
                AnalysisRequest.of(
                        moduleLayout,
                        moduleSymbol,
                        imageLayout,
                        imageSymbol,
                        moduleObject,
                        imageObject);
        AnalysisRequest callerRequest = AnalysisRequest.of(moduleObject, imageObject);
        ArtifactSource source = byteSource(imageBytes(256, 0x5a));
        FactValue.StructLayoutValue imageLayoutValue =
                new FactValue.StructLayoutValue(
                        new LayoutType.StructType(
                                "small",
                                UInt64.fromBits(1),
                                List.of(
                                        new LayoutMember(
                                                "byte",
                                                UInt64.fromBits(0),
                                                0,
                                                new LayoutType.IntegerType(8, false)))));
        FactValue.AddressValue imageSymbolValue =
                new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE);
        FactReport missingModule =
                CombinedFactReport.merge(
                        dependencyRequest,
                        PRODUCER,
                        List.of(
                                scopedDependencyReport(
                                        dependencyRequest,
                                        ProviderKind.BTF,
                                        SourceKind.RAW_BTF,
                                        DetectedFormat.RAW_BTF,
                                        imageLayout,
                                        imageLayoutValue,
                                        moduleLayout,
                                        List.of()),
                                scopedDependencyReport(
                                        dependencyRequest,
                                        ProviderKind.SYMBOL,
                                        SourceKind.SYSTEM_MAP,
                                        DetectedFormat.SYMBOL_TEXT,
                                        imageSymbol,
                                        imageSymbolValue,
                                        moduleSymbol,
                                        List.of())));
        FactValue.StructLayoutValue conflictingLayout =
                new FactValue.StructLayoutValue(
                        new LayoutType.StructType(
                                "small",
                                UInt64.fromBits(2),
                                List.of(
                                        new LayoutMember(
                                                "byte",
                                                UInt64.fromBits(0),
                                                0,
                                                new LayoutType.IntegerType(8, false)))));
        FactReport conflictingModule =
                CombinedFactReport.merge(
                        dependencyRequest,
                        PRODUCER,
                        List.of(
                                scopedDependencyReport(
                                        dependencyRequest,
                                        ProviderKind.BTF,
                                        SourceKind.RAW_BTF,
                                        DetectedFormat.RAW_BTF,
                                        imageLayout,
                                        imageLayoutValue,
                                        moduleLayout,
                                        List.of(imageLayoutValue, conflictingLayout)),
                                scopedDependencyReport(
                                        dependencyRequest,
                                        ProviderKind.SYMBOL,
                                        SourceKind.SYSTEM_MAP,
                                        DetectedFormat.SYMBOL_TEXT,
                                        imageSymbol,
                                        imageSymbolValue,
                                        moduleSymbol,
                                        List.of())));
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            for (FactReport dependencies : List.of(missingModule, conflictingModule)) {
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                callerRequest, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                assertEquals(FactState.UNSUPPORTED, report.result(moduleObject).state());
                assertTrue(report.result(moduleObject).attempts().isEmpty());
                assertTrue(report.result(moduleObject).supportingFacts().isEmpty());
                assertEquals(FactState.VALUE, report.result(imageObject).state());
            }
        }
    }

    /** Checks that equal object queries with different policies remain isolated. */
    @Test
    void preparedStaticDataKeepsSameObjectQueriesWithDifferentPoliciesIsolated() throws Exception {
        VerificationPolicy oneFamily = new VerificationPolicy.RequireIndependentFamilies(1);
        VerificationPolicy twoFamilies = new VerificationPolicy.RequireIndependentFamilies(2);
        FactQuery.InitializedObject first =
                FactQuery.initializedObject("init_small", "small", oneFamily);
        FactQuery.InitializedObject second =
                FactQuery.initializedObject("init_small", "small", twoFamilies);
        FactQuery.StructLayout firstLayout =
                FactQuery.structLayout(first.scope(), first.typeName(), oneFamily);
        FactQuery.StructLayout secondLayout =
                FactQuery.structLayout(second.scope(), second.typeName(), twoFamilies);
        FactQuery.SymbolLookup firstSymbol =
                FactQuery.symbol(
                        first.scope(), first.symbolName(), AddressSpace.TEXT_RELATIVE, oneFamily);
        FactQuery.SymbolLookup secondSymbol =
                FactQuery.symbol(
                        second.scope(),
                        second.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        twoFamilies);
        AnalysisRequest request =
                AnalysisRequest.of(
                        firstLayout, secondLayout, firstSymbol, secondSymbol, first, second);
        ArtifactSource source = compressedBootSource(false, false);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolAndroidBoot(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            AnalysisRequest.of(second, first),
                            image,
                            dependencies,
                            UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(FactState.VALUE, report.result(first).state());
            assertEquals(FactState.NO_CANDIDATE, report.result(second).state());
            assertEquals(1, report.result(second).attempts().size());
            assertEquals(
                    "static.dependency_layout_value",
                    report.result(second).attempts().get(0).reason().value());
            var strictLayout =
                    report.result(second).supportingFacts().stream()
                            .filter(fact -> fact.query() instanceof FactQuery.StructLayout)
                            .findFirst()
                            .orElseThrow()
                            .result();
            assertEquals(FactState.VALUE, strictLayout.state());
            assertEquals(1, strictLayout.candidates().size());
            assertFalse(strictLayout.usable());
            assertEquals(2, report.result(second).supportingFacts().size());
            assertEquals(1, report.result(first).candidates().size());

            byte[] failedBytes = imageBytes(256, 0x5a);
            PreparationOutcome.Ready failedPrepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(
                                    TestSources.arm64Image(
                                            faultingImageSource(failedBytes, "read"))));
            try (PreparedResources failedOwner = failedPrepared.resources()) {
                Arm64Image failedImage = (Arm64Image) failedOwner.resources().get(0);
                ExtractionOutcome<ProviderFactReport> failedOutcome =
                        KernelExtractors.extractStaticData(
                                AnalysisRequest.of(second, first),
                                failedImage,
                                dependencies,
                                UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        failedOutcome,
                        () -> outcomeText(failedOutcome));
                ProviderFactReport failedReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) failedOutcome).report();
                assertEquals(SourceState.READ_FAILED, failedReport.sources().get(0).state());
                assertEquals(
                        ProviderTerminalState.NOT_APPLICABLE,
                        failedReport.attempts().get(0).terminal());
                for (FactQuery.InitializedObject query : List.of(second, first)) {
                    FactResult<FactValue.InitializedObjectValue> result =
                            failedReport.result(query);
                    assertEquals(FactState.FAILED, result.state());
                    assertFalse(result.complete());
                    assertTrue(result.candidates().isEmpty());
                    assertEquals(2, result.supportingFacts().size());
                    assertEquals(FactAttempt.State.FAILED, result.attempts().get(0).state());
                }
                var failedStrictLayout =
                        failedReport.result(second).supportingFacts().get(0).result();
                assertEquals(FactState.VALUE, failedStrictLayout.state());
                assertFalse(failedStrictLayout.usable());
            }
        }
    }

    /** Checks projection of same-name policies through distinct typed handles. */
    @Test
    void preparedStaticDataProjectsTwoUsableSameNamePoliciesByTypedHandle() throws Exception {
        VerificationPolicy policyA = new VerificationPolicy.RequireIndependentFamilies(1);
        VerificationPolicy policyB = new VerificationPolicy.RequireIndependentFamilies(2);
        FactQuery.InitializedObject objectA =
                FactQuery.initializedObject("init_same", "small", policyA);
        FactQuery.InitializedObject objectB =
                FactQuery.initializedObject("init_same", "small", policyB);
        FactQuery.StructLayout layoutA = FactQuery.structLayout(objectA.scope(), "small", policyA);
        FactQuery.StructLayout layoutB = FactQuery.structLayout(objectB.scope(), "small", policyB);
        FactQuery.SymbolLookup symbolA =
                FactQuery.symbol(
                        objectA.scope(), objectA.symbolName(), AddressSpace.TEXT_RELATIVE, policyA);
        FactQuery.SymbolLookup symbolB =
                FactQuery.symbol(
                        objectB.scope(), objectB.symbolName(), AddressSpace.TEXT_RELATIVE, policyB);
        AnalysisRequest dependenciesRequest =
                AnalysisRequest.of(layoutA, layoutB, symbolA, symbolB, objectA, objectB);
        LayoutType.StructType oneByte =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        LayoutType.StructType twoBytes =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(2),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false)),
                                new LayoutMember(
                                        "next",
                                        UInt64.fromBits(1),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        byte[] bytes = imageBytes(256, 0x5a);
        bytes[65] = 0x6b;
        ArtifactSource source = byteSource(bytes);
        for (boolean different : List.of(false, true)) {
            java.util.function.Function<FactQuery<?>, FactValue> valueFor =
                    query -> {
                        if (query.equals(layoutA)) return new FactValue.StructLayoutValue(oneByte);
                        if (query.equals(layoutB))
                            return new FactValue.StructLayoutValue(different ? twoBytes : oneByte);
                        if (query.equals(symbolA))
                            return new FactValue.AddressValue(
                                    UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE);
                        if (query.equals(symbolB))
                            return new FactValue.AddressValue(
                                    UInt64.fromBits(different ? 65 : 64),
                                    AddressSpace.TEXT_RELATIVE);
                        return null;
                    };
            ProviderFactReport btf =
                    policyDependencyReport(
                            dependenciesRequest,
                            ProviderKind.BTF,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            valueFor);
            ProviderFactReport symbols =
                    policyDependencyReport(
                            dependenciesRequest,
                            ProviderKind.SYMBOL,
                            SourceKind.SYSTEM_MAP,
                            DetectedFormat.SYMBOL_TEXT,
                            valueFor);
            FactReport dependencies =
                    CombinedFactReport.merge(dependenciesRequest, PRODUCER, List.of(btf, symbols));
            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.arm64Image(source)));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = (Arm64Image) owner.resources().get(0);
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                AnalysisRequest.of(objectB, objectA),
                                image,
                                dependencies,
                                UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                FactResult<FactValue.InitializedObjectValue> resultA = report.result(objectA);
                FactResult<FactValue.InitializedObjectValue> resultB = report.result(objectB);
                assertEquals(FactState.VALUE, resultA.state());
                assertEquals(FactState.VALUE, resultB.state());
                assertEquals(2, resultA.supportingFacts().size());
                assertEquals(2, resultB.supportingFacts().size());
                long sizeA = resultA.candidates().get(0).value().value().byteSize().toBits();
                long sizeB = resultB.candidates().get(0).value().value().byteSize().toBits();
                assertEquals(different ? 1L : sizeA, sizeA);
                assertEquals(different ? 2L : sizeA, sizeB);
                if (!different)
                    assertEquals(
                            resultA.candidates().get(0).value(),
                            resultB.candidates().get(0).value());
                else
                    assertNotEquals(
                            resultA.candidates().get(0).value(),
                            resultB.candidates().get(0).value());
            }
        }

        java.util.function.Function<FactQuery<?>, FactValue> fullyUsable =
                query -> {
                    if (query.equals(layoutA)) return new FactValue.StructLayoutValue(oneByte);
                    if (query.equals(layoutB)) return new FactValue.StructLayoutValue(twoBytes);
                    if (query.equals(symbolA))
                        return new FactValue.AddressValue(
                                UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE);
                    if (query.equals(symbolB))
                        return new FactValue.AddressValue(
                                UInt64.fromBits(65), AddressSpace.TEXT_RELATIVE);
                    return null;
                };
        ProviderFactReport baseBtf =
                policyDependencyReport(
                        dependenciesRequest,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        fullyUsable);
        ProviderFactReport baseSymbols =
                policyDependencyReport(
                        dependenciesRequest,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        fullyUsable);
        ProviderFactReport conflictLayout =
                policyDependencyReport(
                        dependenciesRequest,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        query ->
                                query.equals(layoutA)
                                        ? new FactValue.StructLayoutValue(twoBytes)
                                        : null);
        FactReport conflictDependencies =
                CombinedFactReport.merge(
                        dependenciesRequest,
                        PRODUCER,
                        List.of(baseBtf, baseSymbols, conflictLayout));

        java.util.function.Function<FactQuery<?>, FactValue> withoutFirstLayout =
                query -> query.equals(layoutA) ? null : fullyUsable.apply(query);
        ProviderFactReport failedBaseBtf =
                policyDependencyReport(
                        dependenciesRequest,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        withoutFirstLayout);
        ProviderFactReport failedBaseSymbols =
                policyDependencyReport(
                        dependenciesRequest,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        withoutFirstLayout);
        ProviderFactReport failedLayout =
                failedDependencyReport(
                        dependenciesRequest,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        layoutA,
                        FactState.FAILED);
        FactReport failedDependencies =
                CombinedFactReport.merge(
                        dependenciesRequest,
                        PRODUCER,
                        List.of(failedBaseBtf, failedBaseSymbols, failedLayout));

        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            for (var testCase :
                    List.of(
                            new Object[] {conflictDependencies, FactState.CONFLICT},
                            new Object[] {failedDependencies, FactState.FAILED})) {
                FactReport dependencies = (FactReport) testCase[0];
                FactState expected = (FactState) testCase[1];
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                AnalysisRequest.of(objectA, objectB),
                                image,
                                dependencies,
                                UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                assertEquals(expected, report.result(objectA).state());
                assertTrue(report.result(objectA).candidates().isEmpty());
                assertEquals(2, report.result(objectA).supportingFacts().size());
                assertEquals(FactState.VALUE, report.result(objectB).state());
                assertEquals(1, report.result(objectB).candidates().size());
            }
        }
    }

    /** Checks that a borrow keeps its prepared owner alive through projection. */
    @Test
    void preparedStaticDataBorrowKeepsOwnerAliveUntilProjectionCompletes() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource dependencySource = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        dependencySource,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        dependencySource,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        bytes.length);
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        request,
                                        List.of(
                                                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                                                btf.extract(
                                                                        request,
                                                                        TestSources.rawInput(
                                                                                dependencySource,
                                                                                BtfTarget
                                                                                        .AARCH64_LE)))
                                                        .report(),
                                                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                                                symbols.extract(
                                                                        request,
                                                                        TestSources.symbolSystemMap(
                                                                                dependencySource)))
                                                        .report())))
                        .report();

        CountDownLatch readEntered = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        ArtifactSource root = byteSource(bytes);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(
                                new ResourceAttempt(
                                        TestSources.borrow(root),
                                        SourceKind.ARM64_IMAGE,
                                        SourceState.READY,
                                        new StableCode("resource.ready"),
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(bytes.length),
                                        null)),
                        bytes.length,
                        (offset, length) -> {
                            if (offset == 64L) {
                                readEntered.countDown();
                                try {
                                    if (!releaseRead.await(5, TimeUnit.SECONDS))
                                        throw new UncheckedIOException(
                                                new IOException("read latch timed out"));
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    throw new UncheckedIOException(new IOException(interrupted));
                                }
                            }
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        },
                        List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        TestSources.borrow(root),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        List.of(),
                        List.of(
                                new CoordinateMapping.Exact(
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(0),
                                        UInt64.fromBits(bytes.length))));
        Arm64Image image =
                PreparedResourcesAccess.addArm64Image(
                        owner,
                        origin,
                        bytes.length,
                        UInt64.fromBits(bytes.length),
                        Endianness.LITTLE,
                        0);
        AtomicReference<ExtractionOutcome<ProviderFactReport>> result = new AtomicReference<>();
        AtomicReference<Throwable> threadFailure = new AtomicReference<>();
        Thread extraction =
                new Thread(
                        () -> {
                            try {
                                result.set(
                                        KernelExtractors.extractStaticData(
                                                request, image, dependencies, UInt64.fromBits(0)));
                            } catch (Throwable failure) {
                                threadFailure.set(failure);
                            }
                        },
                        "prepared-static-data-call");
        var closer = new PreparedCloseProbe(owner);
        extraction.start();
        try {
            assertTrue(
                    readEntered.await(5, TimeUnit.SECONDS),
                    "prepared decode must enter the borrowed Image read");
            closer.startAndAwaitWait();
            assertThrows(
                    IllegalStateException.class,
                    () -> PreparedResourcesAccess.borrow(List.of(image)).close());
        } finally {
            releaseRead.countDown();
            extraction.join(5000);
            closer.awaitCompletion();
        }
        assertFalse(extraction.isAlive());
        if (threadFailure.get() != null)
            throw new AssertionError("prepared call/close failed", threadFailure.get());
        assertInstanceOf(
                ExtractionOutcome.Completed.class, result.get(), () -> outcomeText(result.get()));
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);
        assertEquals(
                FactState.VALUE,
                ((ExtractionOutcome.Completed<ProviderFactReport>) result.get())
                        .report()
                        .result(object)
                        .state());
    }

    /** Checks rejection of unsupported and unbound dependency requests. */
    @Test
    void preparedStaticDataRejectsUnsupportedAndUnboundDependencyRequests() throws Exception {
        AnalysisRequest dependenciesRequest = objectRequest("init_small", "small");
        FactQuery.InitializedObject imageObject =
                (FactQuery.InitializedObject) dependenciesRequest.queries().get(2);
        FactScope moduleScope = FactScope.kernelModule("sample");
        FactQuery.InitializedObject moduleObject =
                FactQuery.initializedObject(
                        moduleScope,
                        imageObject.symbolName(),
                        imageObject.typeName(),
                        imageObject.verification());
        ArtifactSource source = byteSource(imageBytes(256, 0x5a));
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        256);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        256);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        dependenciesRequest,
                                        TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(
                                        dependenciesRequest, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        dependenciesRequest, List.of(btfReport, symbolReport)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);

            ExtractionOutcome<ProviderFactReport> unsupported =
                    KernelExtractors.extractStaticData(
                            AnalysisRequest.of(moduleObject),
                            image,
                            dependencies,
                            UInt64.fromBits(0));
            assertRejectedDetail(unsupported, "static.dependency_invalid");

            FactQuery.StructLayout layoutQuery =
                    (FactQuery.StructLayout) dependenciesRequest.queries().get(0);
            AnalysisRequest layoutOnlyRequest = AnalysisRequest.of(layoutQuery);
            FactReport missingDeclarations =
                    EngineFactReportFixtures.report(
                            layoutOnlyRequest,
                            PRODUCER,
                            ProviderKind.BTF,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            UInt64.fromBits(256),
                            query -> true,
                            query -> new FactValue.StructLayoutValue(layout));
            ExtractionOutcome<ProviderFactReport> undeclared =
                    KernelExtractors.extractStaticData(
                            dependenciesRequest, image, missingDeclarations, UInt64.fromBits(0));
            assertRejectedDetail(undeclared, "object.dependencies_required");

            ExtractorBuildIdentity otherProducer =
                    new ExtractorBuildIdentity(
                            DistributionKind.LOCAL,
                            "io.github.nickji2019:kse-test-other",
                            "0.0-test",
                            "different",
                            SourceTreeState.DIRTY);
            ProviderFactReport otherBtf =
                    EngineFactReportFixtures.report(
                            dependenciesRequest,
                            otherProducer,
                            ProviderKind.BTF,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            UInt64.fromBits(256),
                            query -> query.equals(dependenciesRequest.queries().get(0)),
                            query ->
                                    query.equals(dependenciesRequest.queries().get(0))
                                            ? new FactValue.StructLayoutValue(layout)
                                            : null);
            ProviderFactReport otherSymbols =
                    EngineFactReportFixtures.report(
                            dependenciesRequest,
                            otherProducer,
                            ProviderKind.SYMBOL,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            UInt64.fromBits(256),
                            query -> query.equals(dependenciesRequest.queries().get(1)),
                            query ->
                                    query.equals(dependenciesRequest.queries().get(1))
                                            ? new FactValue.AddressValue(
                                                    UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE)
                                            : null);
            FactReport mismatchedProducer =
                    CombinedFactReport.merge(
                            dependenciesRequest, otherProducer, List.of(otherBtf, otherSymbols));
            ExtractionOutcome<ProviderFactReport> mismatch =
                    KernelExtractors.extractStaticData(
                            dependenciesRequest, image, mismatchedProducer, UInt64.fromBits(0));
            assertRejectedDetail(mismatch, "static.dependency_invalid");

            ExtractionOutcome<ProviderFactReport> mismatchAndMissing =
                    KernelExtractors.extractStaticData(
                            dependenciesRequest, image, missingDeclarations, UInt64.fromBits(0));
            assertRejectedDetail(mismatchAndMissing, "object.dependencies_required");
            FactReport wrongProducerWithoutCompanions =
                    EngineFactReportFixtures.report(
                            layoutOnlyRequest,
                            otherProducer,
                            ProviderKind.BTF,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            UInt64.fromBits(256),
                            query -> true,
                            query -> new FactValue.StructLayoutValue(layout));
            ExtractionOutcome<ProviderFactReport> wrongProducerAndMissing =
                    KernelExtractors.extractStaticData(
                            dependenciesRequest,
                            image,
                            wrongProducerWithoutCompanions,
                            UInt64.fromBits(0));
            assertRejectedDetail(wrongProducerAndMissing, "static.dependency_invalid");
        }
    }

    /** Checks raw image and boot payload reads with unsigned object-range validation. */
    @Test
    void preparedStaticDataReadsRawImageAndBootPayloadAndChecksUnsignedObjectRange()
            throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] imageBytes = imageBytes(256, 0x5a);
        imageBytes[255] = 0x33;
        for (int bootVersion : List.of(0, 3, 4)) {
            boolean boot = bootVersion != 0;
            ArtifactSource root =
                    boot ? rawBootSource(imageBytes, bootVersion) : byteSource(imageBytes);
            KernelEvidenceProvider<BtfInput> btf =
                    provider(
                            ProviderKind.BTF,
                            root,
                            new ProbeSpec.BtfStructLayout("small"),
                            new FactValue.StructLayoutValue(
                                    new LayoutType.StructType(
                                            "small",
                                            UInt64.fromBits(1),
                                            List.of(
                                                    new LayoutMember(
                                                            "byte",
                                                            UInt64.fromBits(0),
                                                            0,
                                                            new LayoutType.IntegerType(
                                                                    8, false))))),
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            sourceSize(root));
            KernelEvidenceProvider<SymbolInput> symbols =
                    provider(
                            ProviderKind.SYMBOL,
                            root,
                            new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                            new FactValue.AddressValue(
                                    UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            sourceSize(root));
            ProviderFactReport btfReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    btf.extract(
                                            request, TestSources.rawInput(root, BtfTarget.AARCH64_LE)))
                            .report();
            ProviderFactReport symbolReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    symbols.extract(request, TestSources.symbolAndroidBoot(root)))
                            .report();
            FactReport dependencies =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.merge(
                                            request, List.of(btfReport, symbolReport)))
                            .report();
            KernelSource source =
                    boot ? TestSources.androidBoot(root) : TestSources.arm64Image(root);
            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class, KernelResources.prepare(source));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = (Arm64Image) owner.resources().get(0);
                FactQuery.InitializedObject query =
                        (FactQuery.InitializedObject) request.queries().get(2);
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                FactValue.InitializedObjectValue value =
                        report.result(query).candidates().get(0).value();
                MemberResult.Value member =
                        assertInstanceOf(
                                MemberResult.Value.class, value.value().members().get(0).read());
                assertEquals(
                        0x5aL, ((InitializedValue.IntegerValue) member.value()).bits().toBits());
                EvidenceLocation location =
                        report.result(query).candidates().get(0).evidence().get(0).location();
                if (boot) {
                    EvidenceLocation.ViewAndLeaf view =
                            assertInstanceOf(EvidenceLocation.ViewAndLeaf.class, location);
                    EvidenceLocation.ArtifactByteRange leaf =
                            assertInstanceOf(
                                    EvidenceLocation.ArtifactByteRange.class, view.leafLocation());
                    assertEquals(4160L, leaf.offset().toBits());
                    assertEquals(1L, leaf.length().toBits());
                } else assertInstanceOf(EvidenceLocation.InitializedObject.class, location);
                assertEquals(
                        boot ? SourceKind.ANDROID_BOOT : SourceKind.ARM64_IMAGE,
                        report.sources().get(0).sourceKind());

                ExtractionOutcome<ProviderFactReport> outOfRange =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(Long.MAX_VALUE));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        outOfRange,
                        () -> outcomeText(outOfRange));
                ProviderFactReport rangeReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outOfRange).report();
                assertEquals(FactState.NO_CANDIDATE, rangeReport.result(query).state());
                assertEquals(
                        "static.object_out_of_range",
                        rangeReport.result(query).attempts().get(0).reason().value());
                assertEquals(SourceState.READY, rangeReport.sources().get(0).state());

                ExtractionOutcome<ProviderFactReport> exactEnd =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(191));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, exactEnd, () -> outcomeText(exactEnd));
                ProviderFactReport exactEndReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) exactEnd).report();
                assertEquals(FactState.VALUE, exactEndReport.result(query).state());
                FactValue.InitializedObjectValue endValue =
                        exactEndReport.result(query).candidates().get(0).value();
                MemberResult.Value lastMember =
                        assertInstanceOf(
                                MemberResult.Value.class, endValue.value().members().get(0).read());
                assertEquals(
                        0x33L,
                        ((InitializedValue.IntegerValue) lastMember.value()).bits().toBits());

                ExtractionOutcome<ProviderFactReport> oneBytePastEnd =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(192));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        oneBytePastEnd,
                        () -> outcomeText(oneBytePastEnd));
                ProviderFactReport pastEndReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) oneBytePastEnd).report();
                assertEquals(FactState.NO_CANDIDATE, pastEndReport.result(query).state());
                assertEquals(
                        "static.object_out_of_range",
                        pastEndReport.result(query).attempts().get(0).reason().value());
            }
        }
    }

    /** Checks mapping of borrowed read faults to source terminal categories. */
    @Test
    void preparedStaticDataMapsBorrowedReadFaultsToSourceTerminalCategories() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource good = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        good,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        good,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(request, TestSources.rawInput(good, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolAndroidBoot(good)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        FactQuery.InitializedObject query = (FactQuery.InitializedObject) request.queries().get(2);
        for (String fault : List.of("denied", "security", "read")) {
            AtomicInteger opens = new AtomicInteger();
            AtomicInteger closes = new AtomicInteger();
            List<Long> offsets = new ArrayList<>();
            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(
                                    TestSources.arm64Image(
                                            faultingImageSource(
                                                    bytes, fault, opens, closes, offsets))));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = (Arm64Image) owner.resources().get(0);
                PreparedResourcesAccess.CallBorrow borrow =
                        PreparedResourcesAccess.borrow(List.of(image));
                try {
                    ExtractionOutcome<ProviderReport> raw =
                            EngineBridge.extractPreparedStaticData(
                                    AnalysisRequestAdapter.toLegacy(request),
                                    request,
                                    TestSources.staticBoot(
                                            image.origin().root(),
                                            UInt64.fromBits(0),
                                            dependencies),
                                    image,
                                    borrow);
                    assertInstanceOf(
                            ExtractionOutcome.Completed.class, raw, () -> outcomeText(raw));
                    ProviderReport sourceReport =
                            ((ExtractionOutcome.Completed<ProviderReport>) raw).report();
                    SourceReport original = sourceReport.sources().get(0);
                    SourceReport forged =
                            new SourceReport(
                                    original.sourceKind(),
                                    original.detectedFormat(),
                                    original.state(),
                                    UInt64.fromBits(borrow.rootSourceSize(image) + 1),
                                    original.reasonCode(),
                                    original.conversionSteps(),
                                    original.observations());
                    ProviderReport malformed =
                            new ProviderReport(
                                    sourceReport.kind(),
                                    sourceReport.terminal(),
                                    sourceReport.reasonCode(),
                                    sourceReport.producer(),
                                    sourceReport.diagnostics(),
                                    List.of(forged));
                    assertFalse(
                            io.github.nickji2019.kernelsymbolextractor.api.internal
                                    .PreparedStaticDataReportValidator.validPreparedProvider(
                                    request,
                                    malformed,
                                    dependencies,
                                    image,
                                    borrow.rootSourceSize(image),
                                    UInt64.fromBits(0)));
                } finally {
                    borrow.close();
                }
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                assertEquals(
                        switch (fault) {
                            case "denied", "security" -> SourceState.DENIED;
                            default -> SourceState.READ_FAILED;
                        },
                        report.sources().get(0).state());
                assertEquals(
                        switch (fault) {
                            case "denied", "security" -> "static.denied";
                            default -> "static.read_failed";
                        },
                        report.sources().get(0).reason().value());
                assertEquals(
                        ProviderTerminalState.NOT_APPLICABLE, report.attempts().get(0).terminal());
                SourceAttempt deniedSource = report.sources().get(0);
                assertEquals(FactScope.kernelImage(), deniedSource.scope());
                assertEquals(SourceKind.ARM64_IMAGE, deniedSource.sourceKind());
                assertEquals(DetectedFormat.ARM64_IMAGE, deniedSource.detectedFormat());
                assertEquals(UInt64.fromBits(bytes.length), deniedSource.sourceByteCount());
                assertEquals(FactState.FAILED, report.result(query).state());
                assertFalse(report.result(query).complete());
                assertTrue(report.result(query).candidates().isEmpty());
                assertEquals(
                        FactAttempt.State.FAILED, report.result(query).attempts().get(0).state());
                assertEquals(2, report.result(query).supportingFacts().size());
                assertSame(
                        dependencies.result((FactQuery.StructLayout) request.queries().get(0)),
                        report.result(query).supportingFacts().stream()
                                .filter(item -> item.query().equals(request.queries().get(0)))
                                .findFirst()
                                .orElseThrow()
                                .result());
            }
            assertEquals(1, opens.get(), fault);
            assertEquals(1, closes.get(), fault);
            assertTrue(offsets.contains(64L), fault);
        }
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.arm64Image(faultingImageSource(bytes, "contract"))));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertSourceContractFailure(outcome);
        }
    }

    /** Checks nonusable dependencies avoid opening the source and retain their states. */
    @Test
    void preparedStaticDataDoesNotOpenWhenEveryDependencyIsNonusableAndPreservesState()
            throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        FactQuery.StructLayout layout = (FactQuery.StructLayout) request.queries().get(0);
        FactQuery.SymbolLookup symbol = (FactQuery.SymbolLookup) request.queries().get(1);
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);
        ArtifactSource source = byteSource(imageBytes(256, 0x5a));
        for (FactQuery<?> failedDependency : List.of(layout, symbol)) {
            for (FactState dependencyState :
                    List.of(
                            FactState.INVALID,
                            FactState.FAILED,
                            FactState.CONFLICT,
                            FactState.NO_CANDIDATE)) {
                FactReport dependencies =
                        dependenciesWithState(request, failedDependency, dependencyState);
                PreparationOutcome.Ready prepared =
                        assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.arm64Image(
                                                faultingImageSource(
                                                        imageBytes(256, 0x5a), "read"))));
                try (PreparedResources owner = prepared.resources()) {
                    Arm64Image image = (Arm64Image) owner.resources().get(0);
                    ExtractionOutcome<ProviderFactReport> outcome =
                            KernelExtractors.extractStaticData(
                                    request, image, dependencies, UInt64.fromBits(0));
                    assertInstanceOf(
                            ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                    ProviderFactReport report =
                            ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                    FactResult<FactValue.InitializedObjectValue> result = report.result(object);
                    FactState expected =
                            switch (dependencyState) {
                                case INVALID -> FactState.INVALID;
                                case FAILED -> FactState.FAILED;
                                case CONFLICT -> FactState.CONFLICT;
                                default -> FactState.NO_CANDIDATE;
                            };
                    assertEquals(
                            expected, result.state(), failedDependency + " / " + dependencyState);
                    assertFalse(result.complete());
                    assertTrue(result.candidates().isEmpty());
                    assertEquals(2, result.supportingFacts().size());
                    assertSame(
                            dependencies.result(layout),
                            result.supportingFacts().stream()
                                    .filter(item -> item.query().equals(layout))
                                    .findFirst()
                                    .orElseThrow()
                                    .result());
                    assertSame(
                            dependencies.result(symbol),
                            result.supportingFacts().stream()
                                    .filter(item -> item.query().equals(symbol))
                                    .findFirst()
                                    .orElseThrow()
                                    .result());
                    assertEquals(SourceState.NOT_OPENED, report.sources().get(0).state());
                    assertEquals(
                            ProviderTerminalState.NOT_APPLICABLE,
                            report.attempts().get(0).terminal());
                    assertEquals(FactAttempt.State.UNAVAILABLE, result.attempts().get(0).state());
                    assertEquals(
                            "static.dependency_"
                                    + (failedDependency.equals(layout) ? "layout" : "symbol")
                                    + "_"
                                    + dependencyState.name().toLowerCase(java.util.Locale.ROOT),
                            result.attempts().get(0).reason().value());
                }
            }
        }
    }

    /** Checks a closed owner is not admitted when dependencies are unusable. */
    @Test
    void preparedStaticDataClosedOwnerIsNotAdmittedWithoutUsableDependencies() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport usableDependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        FactReport unavailableDependencies =
                dependenciesWithState(request, request.queries().get(0), FactState.NO_CANDIDATE);
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        PreparedResources owner = prepared.resources();
        Arm64Image image = (Arm64Image) owner.resources().get(0);
        owner.close();

        ExtractionOutcome<ProviderFactReport> notOpened =
                KernelExtractors.extractStaticData(
                        request, image, unavailableDependencies, UInt64.fromBits(0));
        assertInstanceOf(
                ExtractionOutcome.Completed.class, notOpened, () -> outcomeText(notOpened));
        ProviderFactReport report =
                ((ExtractionOutcome.Completed<ProviderFactReport>) notOpened).report();
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);
        assertEquals(SourceState.NOT_OPENED, report.sources().get(0).state());
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, report.attempts().get(0).terminal());
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(2, report.result(object).supportingFacts().size());

        ExtractionOutcome<ProviderFactReport> closedRead =
                KernelExtractors.extractStaticData(
                        request, image, usableDependencies, UInt64.fromBits(0));
        ExtractionOutcome.Rejected<ProviderFactReport> rejected =
                assertInstanceOf(
                        ExtractionOutcome.Rejected.class,
                        closedRead,
                        () -> outcomeText(closedRead));
        assertEquals(RejectionStage.INPUT_ACQUISITION, rejected.stage());
        assertEquals("resource.closed", rejected.failure().detailCode().value());
    }

    /** Checks a read failure preserves sibling dependency state by typed query. */
    @Test
    void preparedStaticDataReadFailureKeepsSiblingTypedDependencyState() throws Exception {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.StructLayout goodLayout =
                FactQuery.structLayout(FactScope.kernelImage(), "good", policy);
        FactQuery.StructLayout badLayout =
                FactQuery.structLayout(FactScope.kernelImage(), "bad", policy);
        FactQuery.SymbolLookup goodSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_good", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.SymbolLookup badSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_bad", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.InitializedObject goodObject =
                FactQuery.initializedObject("init_good", "good", policy);
        FactQuery.InitializedObject badObject =
                FactQuery.initializedObject("init_bad", "bad", policy);
        AnalysisRequest request =
                AnalysisRequest.of(
                        goodLayout, badLayout, goodSymbol, badSymbol, goodObject, badObject);
        ArtifactSource source = byteSource(imageBytes(256, 0x5a));
        for (FactQuery<?> badDependency : List.of(badLayout, badSymbol)) {
            for (FactState state :
                    List.of(
                            FactState.INVALID,
                            FactState.FAILED,
                            FactState.CONFLICT,
                            FactState.NO_CANDIDATE)) {
                FactReport dependencies =
                        dependenciesWithSiblingState(request, badDependency, state);
                PreparationOutcome.Ready prepared =
                        assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(
                                        TestSources.arm64Image(
                                                faultingImageSource(
                                                        imageBytes(256, 0x5a), "read"))));
                try (PreparedResources owner = prepared.resources()) {
                    Arm64Image image = (Arm64Image) owner.resources().get(0);
                    ExtractionOutcome<ProviderFactReport> outcome =
                            KernelExtractors.extractStaticData(
                                    request, image, dependencies, UInt64.fromBits(0));
                    assertInstanceOf(
                            ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                    ProviderFactReport report =
                            ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                    assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
                    assertEquals(
                            ProviderTerminalState.NOT_APPLICABLE,
                            report.attempts().get(0).terminal());
                    FactResult<FactValue.InitializedObjectValue> goodResult =
                            report.result(goodObject);
                    assertEquals(FactState.FAILED, goodResult.state());
                    assertFalse(goodResult.complete());
                    assertTrue(goodResult.candidates().isEmpty());
                    assertEquals(2, goodResult.supportingFacts().size());

                    FactResult<FactValue.InitializedObjectValue> badResult =
                            report.result(badObject);
                    FactState expectedBad =
                            switch (state) {
                                case INVALID -> FactState.INVALID;
                                case FAILED -> FactState.FAILED;
                                case CONFLICT -> FactState.CONFLICT;
                                default -> FactState.FAILED;
                            };
                    assertEquals(expectedBad, badResult.state(), badDependency + " / " + state);
                    assertFalse(badResult.complete());
                    assertTrue(badResult.candidates().isEmpty());
                    assertEquals(2, badResult.supportingFacts().size());
                    for (FactQuery<?> query : List.of(badLayout, badSymbol))
                        assertSame(
                                resultFor(dependencies, query),
                                report.result(badObject).supportingFacts().stream()
                                        .filter(item -> item.query().equals(query))
                                        .findFirst()
                                        .orElseThrow()
                                        .result());
                    for (FactQuery<?> query : List.of(goodLayout, goodSymbol))
                        assertSame(
                                resultFor(dependencies, query),
                                report.result(goodObject).supportingFacts().stream()
                                        .filter(item -> item.query().equals(query))
                                        .findFirst()
                                        .orElseThrow()
                                        .result());
                    assertEquals(FactAttempt.State.FAILED, goodResult.attempts().get(0).state());
                }
            }
        }
    }

    /** Checks input failures retain dependency states for each typed handle. */
    @Test
    void preparedStaticDataInputFailedKeepsDependencyStateForEachTypedHandle() throws Exception {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.StructLayout goodLayout =
                FactQuery.structLayout(FactScope.kernelImage(), "good", policy);
        FactQuery.StructLayout badLayout =
                FactQuery.structLayout(FactScope.kernelImage(), "bad", policy);
        FactQuery.SymbolLookup goodSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_good", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.SymbolLookup badSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_bad", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.InitializedObject goodObject =
                FactQuery.initializedObject("init_good", "good", policy);
        FactQuery.InitializedObject badObject =
                FactQuery.initializedObject("init_bad", "bad", policy);
        AnalysisRequest dependenciesRequest =
                AnalysisRequest.of(
                        goodLayout, badLayout, goodSymbol, badSymbol, goodObject, badObject);
        AnalysisRequest typedRequest = AnalysisRequest.of(goodObject, badObject);
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            for (FactState state :
                    List.of(FactState.INVALID, FactState.FAILED, FactState.CONFLICT)) {
                FactReport dependencies =
                        dependenciesWithSiblingState(dependenciesRequest, badLayout, state);
                io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialView view =
                        new io.github.nickji2019.kernelsymbolextractor.internal.session
                                .MaterialView(
                                new io.github.nickji2019.kernelsymbolextractor.internal.session
                                        .BoundedReader() {
                                    /** Returns the size reported by the image view. */
                                    @Override
                                    public long getSize() {
                                        return image.size();
                                    }

                                    /** Reads the requested range from the image view. */
                                    @Override
                                    public ByteBuffer readFully(long offset, int length) {
                                        if (offset == 64L)
                                            throw new InputFailed(
                                                    new StableCode("fixture.input_failed"));
                                        try {
                                            return image.readFully(offset, length);
                                        } catch (IOException failure) {
                                            throw new UncheckedIOException(failure);
                                        }
                                    }
                                },
                                SourceKind.ARM64_IMAGE,
                                DetectedFormat.ARM64_IMAGE,
                                bytes.length,
                                List.of(),
                                image.declaredImageSize().toBits(),
                                Endianness.LITTLE,
                                SourceState.READY,
                                "provider.completed");
                StaticDataInput.AndroidBootWithFacts input =
                        TestSources.staticBoot(
                                image.origin().root(), UInt64.fromBits(0), dependencies);
                ExtractionOutcome<ProviderReport> outcome =
                        StaticDataExtractionCoordinator.INSTANCE.extractPreparedBorrowed(
                                AnalysisRequestAdapter.toLegacy(typedRequest),
                                input,
                                typedRequest,
                                view,
                                io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
                                        .INSTANCE
                                        .getBtfCompact(),
                                new io.github.nickji2019.kernelsymbolextractor.internal.session
                                        .OperationCheckpoint(),
                                () -> PRODUCER);
                ProviderReport report =
                        ((ExtractionOutcome.Completed<ProviderReport>) outcome).report();
                assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
                assertEquals(ProviderTerminalState.NOT_APPLICABLE, report.terminal());
                assertEquals(2, report.sources().get(0).observations().size());
                ProviderObservation.Unavailable good =
                        assertInstanceOf(
                                ProviderObservation.Unavailable.class,
                                report.sources().get(0).observations().get(0));
                ProviderObservation.Unavailable bad =
                        assertInstanceOf(
                                ProviderObservation.Unavailable.class,
                                report.sources().get(0).observations().get(1));
                assertEquals("kse.internal.query.0", good.factKey());
                assertEquals("static.read_failed", good.reason().value());
                assertEquals("kse.internal.query.1", bad.factKey());
                assertEquals(
                        "static.dependency_layout_"
                                + state.name().toLowerCase(java.util.Locale.ROOT),
                        bad.reason().value());
            }
        }
    }

    /** Checks rejection of forged typed ledgers and malformed candidate structure. */
    @Test
    void preparedStaticDataValidatorRejectsForgedTypedLedgerAndCandidateStructure()
            throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);
        AnalysisRequest preparedRequest = AnalysisRequest.of(object);
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        ProviderFactReport secondLayoutEvidence =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(257),
                        query -> query.equals(request.queries().get(0)),
                        query ->
                                query.equals(request.queries().get(0))
                                        ? new FactValue.StructLayoutValue(layout)
                                        : null);
        ProviderFactReport secondSymbolEvidence =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        UInt64.fromBits(257),
                        query -> query.equals(request.queries().get(1)),
                        query ->
                                query.equals(request.queries().get(1))
                                        ? new FactValue.AddressValue(
                                                UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE)
                                        : null);
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        request,
                                        List.of(
                                                btfReport,
                                                secondLayoutEvidence,
                                                symbolReport,
                                                secondSymbolEvidence)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            PreparedResourcesAccess.CallBorrow borrow =
                    PreparedResourcesAccess.borrow(List.of(image));
            try {
                ExtractionOutcome<ProviderReport> raw =
                        EngineBridge.extractPreparedStaticData(
                                AnalysisRequestAdapter.toLegacy(preparedRequest),
                                preparedRequest,
                                TestSources.staticBoot(
                                        image.origin().root(), UInt64.fromBits(0), dependencies),
                                image,
                                borrow);
                ProviderReport valid = ((ExtractionOutcome.Completed<ProviderReport>) raw).report();
                SourceReport sourceReport = valid.sources().get(0);
                ProviderObservation.Candidate candidate =
                        assertInstanceOf(
                                ProviderObservation.Candidate.class,
                                sourceReport.observations().get(0));
                assertEquals(4, candidate.supports().size());
                long rootSize = borrow.rootSourceSize(image);
                assertTrue(
                        validPrepared(
                                valid,
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize,
                                UInt64.fromBits(0)));
                assertFalse(
                        validPrepared(
                                valid,
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize,
                                UInt64.fromBits(1)));
                ProviderObservation.Unavailable forgedRangeMiss =
                        new ProviderObservation.Unavailable(
                                candidate.factKey(),
                                candidate.probe(),
                                new StableCode("static.object_out_of_range"));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid, cloneSource(sourceReport, List.of(forgedRangeMiss))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize,
                                UInt64.fromBits(0)));

                assertFalse(
                        validPrepared(
                                withTerminal(valid, ProviderTerminalState.FAILED),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        new SourceReport(
                                                sourceReport.sourceKind(),
                                                DetectedFormat.GZIP,
                                                sourceReport.state(),
                                                sourceReport.sourceByteCount(),
                                                sourceReport.reasonCode(),
                                                sourceReport.conversionSteps(),
                                                sourceReport.observations())),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        new SourceReport(
                                                SourceKind.ANDROID_BOOT,
                                                sourceReport.detectedFormat(),
                                                sourceReport.state(),
                                                sourceReport.sourceByteCount(),
                                                sourceReport.reasonCode(),
                                                sourceReport.conversionSteps(),
                                                sourceReport.observations())),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                ArtifactConversionStep forgedStep =
                        new ArtifactConversionStep(
                                ArtifactConversionOperation.GZIP_DECOMPRESS,
                                UInt64.fromBits(0),
                                UInt64.fromBits(rootSize),
                                DetectedFormat.ARM64_IMAGE,
                                UInt64.fromBits(image.size()));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        new SourceReport(
                                                sourceReport.sourceKind(),
                                                sourceReport.detectedFormat(),
                                                sourceReport.state(),
                                                sourceReport.sourceByteCount(),
                                                sourceReport.reasonCode(),
                                                List.of(forgedStep),
                                                sourceReport.observations())),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        new SourceReport(
                                                sourceReport.sourceKind(),
                                                sourceReport.detectedFormat(),
                                                SourceState.SOURCE_CORRUPT,
                                                sourceReport.sourceByteCount(),
                                                sourceReport.reasonCode(),
                                                sourceReport.conversionSteps(),
                                                sourceReport.observations())),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(valid, cloneSource(sourceReport, List.of())),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                "kse.internal.query.99",
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                candidate.location(),
                                                                candidate.supports())))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                new ProbeSpec.InitializedObject(
                                                                        "other", "small"),
                                                                candidate.value(),
                                                                candidate.location(),
                                                                candidate.supports())))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));

                FactValue.InitializedObjectValue originalValue =
                        (FactValue.InitializedObjectValue) candidate.value();
                FactValue.InitializedObjectValue wrongValue =
                        new FactValue.InitializedObjectValue(
                                "other",
                                originalValue.typeName(),
                                originalValue.textRelativeOffset(),
                                originalValue.value());
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                wrongValue,
                                                                candidate.location(),
                                                                candidate.supports())))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));

                EvidenceLocation.InitializedObject originalLocation =
                        (EvidenceLocation.InitializedObject) candidate.location();
                EvidenceLocation.InitializedObject wrongLocation =
                        new EvidenceLocation.InitializedObject(
                                originalLocation.symbolName(),
                                originalLocation.typeName(),
                                originalLocation.symbolTextOffset(),
                                originalLocation.textImageOffset(),
                                UInt64.fromBits(originalLocation.imageByteOffset().toBits() + 1),
                                originalLocation.effectiveImageByteCount(),
                                originalLocation.objectByteSize());
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                wrongLocation,
                                                                candidate.supports())))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize,
                                UInt64.fromBits(0)));

                EvidenceLocation.InitializedObject shiftedLocation =
                        new EvidenceLocation.InitializedObject(
                                originalLocation.symbolName(),
                                originalLocation.typeName(),
                                originalLocation.symbolTextOffset(),
                                UInt64.fromBits(1),
                                UInt64.fromBits(originalLocation.imageByteOffset().toBits() + 1),
                                originalLocation.effectiveImageByteCount(),
                                originalLocation.objectByteSize());
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                shiftedLocation,
                                                                candidate.supports())))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize,
                                UInt64.fromBits(0)));

                SupportObservation support = candidate.supports().get(0);
                SourceAttempt evidenceSource = support.source().orElseThrow();
                SourceAttempt forgedSource =
                        new SourceAttempt(
                                evidenceSource.scope(),
                                evidenceSource.sourceKind(),
                                evidenceSource.detectedFormat(),
                                evidenceSource.state(),
                                evidenceSource.reason(),
                                evidenceSource.sourceByteCount(),
                                evidenceSource.providerAttempt());
                SupportObservation wrongSourceSupport =
                        new SupportObservation(
                                support.query(),
                                support.value(),
                                support.method(),
                                support.location(),
                                forgedSource,
                                support.supports(),
                                support.dependencyLink());
                ArrayList<SupportObservation> wrongSourceSupports =
                        new ArrayList<>(candidate.supports());
                wrongSourceSupports.set(0, wrongSourceSupport);
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                candidate.location(),
                                                                wrongSourceSupports)))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));

                SupportObservation linkSupport = candidate.supports().get(0);
                DependencyLink originalLink = linkSupport.dependencyLink().orElseThrow();
                ValueCandidate<FactValue> clonedDependency =
                        new ValueCandidate<>(
                                originalLink.candidate().value(),
                                originalLink.candidate().evidenceLevel(),
                                originalLink.candidate().policySatisfied(),
                                originalLink.candidate().evidence());
                SupportObservation wrongLinkSupport =
                        new SupportObservation(
                                linkSupport.query(),
                                linkSupport.value(),
                                linkSupport.method(),
                                linkSupport.location(),
                                linkSupport.source(),
                                linkSupport.supports(),
                                java.util.Optional.of(
                                        new DependencyLink(
                                                originalLink.query(), clonedDependency)));
                ArrayList<SupportObservation> wrongLinkSupports =
                        new ArrayList<>(candidate.supports());
                wrongLinkSupports.set(0, wrongLinkSupport);
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                candidate.location(),
                                                                wrongLinkSupports)))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));

                ArrayList<SupportObservation> interleavedSupports =
                        new ArrayList<>(candidate.supports());
                SupportObservation secondLayoutSupport = interleavedSupports.get(1);
                interleavedSupports.set(1, interleavedSupports.get(2));
                interleavedSupports.set(2, secondLayoutSupport);
                assertFalse(
                        validPrepared(
                                withSource(
                                        valid,
                                        cloneSource(
                                                sourceReport,
                                                List.of(
                                                        new ProviderObservation.Candidate(
                                                                candidate.factKey(),
                                                                candidate.probe(),
                                                                candidate.value(),
                                                                candidate.location(),
                                                                interleavedSupports)))),
                                preparedRequest,
                                dependencies,
                                image,
                                rootSize));
            } finally {
                borrow.close();
            }
        }
    }

    /** Checks a per-object range miss can coexist with a successful sibling result. */
    @Test
    void preparedStaticDataKeepsPerObjectRangeMissBesideSuccessfulSibling() throws Exception {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.StructLayout layout =
                FactQuery.structLayout(FactScope.kernelImage(), "small", policy);
        FactQuery.SymbolLookup goodSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_good", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.SymbolLookup badSymbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_bad", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.InitializedObject goodObject =
                FactQuery.initializedObject("init_good", "small", policy);
        FactQuery.InitializedObject badObject =
                FactQuery.initializedObject("init_bad", "small", policy);
        AnalysisRequest request =
                AnalysisRequest.of(layout, goodSymbol, badSymbol, goodObject, badObject);
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        LayoutType.StructType layoutValue =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        ProviderFactReport layoutReport =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(bytes.length),
                        query -> query.equals(layout),
                        query ->
                                query.equals(layout)
                                        ? new FactValue.StructLayoutValue(layoutValue)
                                        : null);
        ProviderFactReport goodSymbols =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        UInt64.fromBits(bytes.length),
                        query -> query.equals(goodSymbol),
                        query ->
                                query.equals(goodSymbol)
                                        ? new FactValue.AddressValue(
                                                UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE)
                                        : null);
        ProviderFactReport badSymbols =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        UInt64.fromBits(bytes.length),
                        query -> query.equals(badSymbol),
                        query ->
                                query.equals(badSymbol)
                                        ? new FactValue.AddressValue(
                                                UInt64.fromBits(256), AddressSpace.TEXT_RELATIVE)
                                        : null);
        FactReport dependencies =
                CombinedFactReport.merge(
                        request, PRODUCER, List.of(layoutReport, goodSymbols, badSymbols));
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(FactState.VALUE, report.result(goodObject).state());
            assertEquals(FactState.NO_CANDIDATE, report.result(badObject).state());
            assertEquals(
                    "static.object_out_of_range",
                    report.result(badObject).attempts().get(0).reason().value());
            assertEquals(SourceState.READY, report.sources().get(0).state());
            assertEquals(ProviderTerminalState.COMPLETED, report.attempts().get(0).terminal());
            assertEquals(1, report.result(goodObject).candidates().size());
            assertTrue(report.result(badObject).candidates().isEmpty());
        }
    }

    /** Checks high-bit values and unsigned range overflows are rejected. */
    @Test
    void preparedStaticDataRejectsHighBitAndTwoUnsignedRangeOverflows() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            FactQuery.InitializedObject object =
                    (FactQuery.InitializedObject) request.queries().get(2);
            for (long offset : List.of(Long.MIN_VALUE, -1L)) {
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(offset));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
                assertEquals(
                        "static.object_out_of_range",
                        report.result(object).attempts().get(0).reason().value());
            }
        }

        LayoutType.StructType maximum =
                new LayoutType.StructType("small", UInt64.fromBits(-1L), List.of());
        KernelEvidenceProvider<BtfInput> maxBtf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(maximum),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> maxSymbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(
                                UInt64.fromBits(-1L), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        ProviderFactReport maxBtfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                maxBtf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport maxSymbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                maxSymbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport maxDependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        request, List.of(maxBtfReport, maxSymbolReport)))
                        .report();
        PreparationOutcome.Ready maxPrepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = maxPrepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, maxDependencies, UInt64.fromBits(-1L));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            FactQuery.InitializedObject object =
                    (FactQuery.InitializedObject) request.queries().get(2);
            assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
            assertEquals(
                    "static.object_out_of_range",
                    report.result(object).attempts().get(0).reason().value());
        }
    }

    /** Checks big-endian and zero-size image metadata produce the expected source state. */
    @Test
    void preparedStaticDataRejectsBigEndianAndZeroDeclaredImageSizeWithSourceState()
            throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] base = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(base);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        base.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        base.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);

        byte[] bigEndianBytes = imageBytes(256, 0x5a);
        ByteBuffer.wrap(bigEndianBytes).order(ByteOrder.LITTLE_ENDIAN).putLong(24, 1L);
        PreparationOutcome.Ready bigEndianPrepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.arm64Image(byteSource(bigEndianBytes))));
        try (PreparedResources owner = bigEndianPrepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            assertEquals(Endianness.BIG, image.endianness());
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(SourceState.TARGET_MISMATCH, report.sources().get(0).state());
            assertEquals(ProviderTerminalState.FAILED, report.attempts().get(0).terminal());
            assertEquals(FactState.FAILED, report.result(object).state());
            assertFalse(report.result(object).complete());
            assertTrue(report.result(object).candidates().isEmpty());
            assertEquals(2, report.result(object).supportingFacts().size());
        }

        byte[] zeroDeclaredBytes = imageBytes(256, 0x5a);
        ByteBuffer.wrap(zeroDeclaredBytes).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0L);
        PreparationOutcome.Ready zeroDeclaredPrepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.arm64Image(byteSource(zeroDeclaredBytes))));
        try (PreparedResources owner = zeroDeclaredPrepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            assertEquals(UInt64.fromBits(0), image.declaredImageSize());
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(SourceState.FORMAT_UNSUPPORTED, report.sources().get(0).state());
            assertEquals(ProviderTerminalState.NOT_APPLICABLE, report.attempts().get(0).terminal());
            assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
            assertEquals(
                    "static.format_unsupported",
                    report.result(object).attempts().get(0).reason().value());
            assertEquals(2, report.result(object).supportingFacts().size());
        }
    }

    /** Checks declared image size is clamped to the view at either range edge. */
    @Test
    void preparedStaticDataClampsDeclaredImageSizeToViewAtBothRangeEdges() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().get(2);
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource dependencySource = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        dependencySource,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request,
                                        TestSources.rawInput(dependencySource, BtfTarget.AARCH64_LE)))
                        .report();

        for (long declaredSize : List.of(64L, 512L)) {
            long address = declaredSize == 64L ? 64L : 255L;
            KernelEvidenceProvider<SymbolInput> symbols =
                    provider(
                            ProviderKind.SYMBOL,
                            dependencySource,
                            new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                            new FactValue.AddressValue(
                                    UInt64.fromBits(address), AddressSpace.TEXT_RELATIVE),
                            SourceKind.SYSTEM_MAP,
                            DetectedFormat.SYMBOL_TEXT,
                            bytes.length);
            ProviderFactReport symbolReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    symbols.extract(
                                            request, TestSources.symbolSystemMap(dependencySource)))
                            .report();
            FactReport dependencies =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.merge(
                                            request, List.of(btfReport, symbolReport)))
                            .report();
            byte[] sized = imageBytes(256, 0x5a);
            ByteBuffer.wrap(sized).order(ByteOrder.LITTLE_ENDIAN).putLong(16, declaredSize);
            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.arm64Image(byteSource(sized))));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = (Arm64Image) owner.resources().get(0);
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                if (declaredSize == 64L) {
                    assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
                    assertEquals(
                            "static.object_out_of_range",
                            report.result(object).attempts().get(0).reason().value());
                } else {
                    assertEquals(FactState.VALUE, report.result(object).state());
                    EvidenceLocation.InitializedObject location =
                            assertInstanceOf(
                                    EvidenceLocation.InitializedObject.class,
                                    report.result(object)
                                            .candidates()
                                            .get(0)
                                            .evidence()
                                            .get(0)
                                            .location());
                    assertEquals(255L, location.imageByteOffset().toBits());
                    assertEquals(256L, location.effectiveImageByteCount().toBits());
                }
            }
        }
    }

    /** Checks decoding of a fixed nested byte fixture using image offsets. */
    @Test
    void preparedStaticDataDecodesFixedNestedByteOracleFromImageOffsets() throws Exception {
        AnalysisRequest request = objectRequest("init_nested", "outer");
        byte[] oracle =
                new byte[] {0x7f, (byte) 0xfe, (byte) 0xff, 0x02, 0x11, 0x22, (byte) 0xa5, 0x00};
        byte[] imageBytes = imageBytes(256, 0);
        System.arraycopy(oracle, 0, imageBytes, 64, oracle.length);
        ArtifactSource source = byteSource(imageBytes);
        LayoutType.IntegerType u8 = new LayoutType.IntegerType(8, false);
        LayoutType.StructType inner =
                new LayoutType.StructType(
                        "inner",
                        UInt64.fromBits(5),
                        List.of(
                                new LayoutMember(
                                        "signed",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(16, true)),
                                new LayoutMember("count", UInt64.fromBits(2), 0, u8),
                                new LayoutMember(
                                        "bytes",
                                        UInt64.fromBits(3),
                                        0,
                                        new LayoutType.ArrayType(u8, 2))));
        LayoutType.StructType outer =
                new LayoutType.StructType(
                        "outer",
                        UInt64.fromBits(8),
                        List.of(
                                new LayoutMember("tag", UInt64.fromBits(0), 0, u8),
                                new LayoutMember("inner", UInt64.fromBits(1), 0, inner),
                                new LayoutMember("tail", UInt64.fromBits(6), 0, u8)));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("outer"),
                        new FactValue.StructLayoutValue(outer),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        imageBytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_nested", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        imageBytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            FactQuery.InitializedObject query =
                    (FactQuery.InitializedObject) request.queries().get(2);
            FactValue.InitializedObjectValue object =
                    report.result(query).candidates().get(0).value();
            assertEquals(64L, object.textRelativeOffset().toBits());
            assertEquals(8L, object.value().byteSize().toBits());
            assertEquals(3, object.value().members().size());
            InitializedValue.StructValue value = object.value();
            InitializedValue.IntegerValue tag =
                    (InitializedValue.IntegerValue)
                            assertInstanceOf(
                                            MemberResult.Value.class, value.members().get(0).read())
                                    .value();
            assertEquals(0x7fL, tag.bits().toBits());
            InitializedValue.StructValue nested =
                    (InitializedValue.StructValue)
                            assertInstanceOf(
                                            MemberResult.Value.class, value.members().get(1).read())
                                    .value();
            InitializedValue.IntegerValue signed =
                    (InitializedValue.IntegerValue)
                            assertInstanceOf(
                                            MemberResult.Value.class,
                                            nested.members().get(0).read())
                                    .value();
            assertTrue(signed.signed());
            assertEquals(0xfffeL, signed.bits().toBits());
            InitializedValue.IntegerValue count =
                    (InitializedValue.IntegerValue)
                            assertInstanceOf(
                                            MemberResult.Value.class,
                                            nested.members().get(1).read())
                                    .value();
            assertEquals(2L, count.bits().toBits());
            InitializedValue.ArrayValue array =
                    (InitializedValue.ArrayValue)
                            assertInstanceOf(
                                            MemberResult.Value.class,
                                            nested.members().get(2).read())
                                    .value();
            assertEquals(
                    List.of(0x11L, 0x22L),
                    array.elements().stream()
                            .map(
                                    element ->
                                            ((InitializedValue.IntegerValue) element)
                                                    .bits()
                                                    .toBits())
                            .toList());
            InitializedValue.IntegerValue tail =
                    (InitializedValue.IntegerValue)
                            assertInstanceOf(
                                            MemberResult.Value.class, value.members().get(2).read())
                                    .value();
            assertEquals(0xa5L, tail.bits().toBits());
            EvidenceLocation.InitializedObject location =
                    assertInstanceOf(
                            EvidenceLocation.InitializedObject.class,
                            report.result(query).candidates().get(0).evidence().get(0).location());
            assertEquals(64L, location.imageByteOffset().toBits());
            assertEquals(8L, location.objectByteSize().toBits());
        }
    }

    /** Checks direct decoding of gzip and legacy LZ4 raw images. */
    @Test
    void preparedStaticDataDirectlyDecodesGzipAndLegacyLz4RawImages() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] rawImage = imageBytes(256, 0x6b);
        ArtifactSource dependencySource = byteSource(rawImage);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        dependencySource,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        rawImage.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        dependencySource,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        rawImage.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request,
                                        TestSources.rawInput(dependencySource, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(
                                        request, TestSources.symbolSystemMap(dependencySource)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();

        for (boolean lz4 : List.of(false, true)) {
            ArtifactSource compressed = compressedRawImageSource(rawImage, lz4);
            long rootSize = sourceSize(compressed);
            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.arm64Image(compressed)));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
                assertEquals((byte) 0x6b, image.readFully(64, 1).asReadOnlyBuffer().get());
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
                FactQuery.InitializedObject query =
                        (FactQuery.InitializedObject) request.queries().get(2);
                assertEquals(FactState.VALUE, report.result(query).state());
                MemberResult.Value member =
                        assertInstanceOf(
                                MemberResult.Value.class,
                                report.result(query)
                                        .candidates()
                                        .get(0)
                                        .value()
                                        .value()
                                        .members()
                                        .get(0)
                                        .read());
                assertEquals(
                        0x6bL, ((InitializedValue.IntegerValue) member.value()).bits().toBits());
                SourceAttempt sourceAttempt = report.sources().get(0);
                assertEquals(SourceKind.ARM64_IMAGE, sourceAttempt.sourceKind());
                assertEquals(
                        lz4 ? DetectedFormat.LZ4_LEGACY : DetectedFormat.GZIP,
                        sourceAttempt.detectedFormat());
                assertEquals(rootSize, sourceAttempt.sourceByteCount().toBits());
                EvidenceLocation.ViewAndLeaf location =
                        assertInstanceOf(
                                EvidenceLocation.ViewAndLeaf.class,
                                report.result(query)
                                        .candidates()
                                        .get(0)
                                        .evidence()
                                        .get(0)
                                        .location());
                assertInstanceOf(EvidenceLocation.InitializedObject.class, location.viewLocation());
                EvidenceLocation.ArtifactByteRange leaf =
                        assertInstanceOf(
                                EvidenceLocation.ArtifactByteRange.class, location.leafLocation());
                assertEquals(0L, leaf.offset().toBits());
                assertEquals(rootSize, leaf.length().toBits());
                ViewProvenance.SingleSourcePath provenance =
                        assertInstanceOf(
                                ViewProvenance.SingleSourcePath.class, location.provenance());
                assertEquals(1, provenance.steps().size());
                assertEquals(
                        lz4
                                ? ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS
                                : ArtifactConversionOperation.GZIP_DECOMPRESS,
                        provenance.steps().get(0).operation());
                assertEquals(rootSize, provenance.steps().get(0).inputLength().toBits());
                assertEquals(rawImage.length, provenance.steps().get(0).outputByteCount().toBits());
            }
        }
    }

    /** Checks all-range-miss results preserve converted-view lineage. */
    @Test
    void preparedStaticDataAllRangeMissPreservesConvertedViewLineage() throws Exception {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.StructLayout layout =
                FactQuery.structLayout(FactScope.kernelImage(), "small", policy);
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        FactScope.kernelImage(), "init_oob", AddressSpace.TEXT_RELATIVE, policy);
        FactQuery.InitializedObject object =
                FactQuery.initializedObject("init_oob", "small", policy);
        AnalysisRequest request = AnalysisRequest.of(layout, symbol, object);
        LayoutType.StructType layoutValue =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        ProviderFactReport layoutReport =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(1),
                        query -> query.equals(layout),
                        query ->
                                query.equals(layout)
                                        ? new FactValue.StructLayoutValue(layoutValue)
                                        : null);
        ProviderFactReport symbolReport =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        UInt64.fromBits(1),
                        query -> query.equals(symbol),
                        query ->
                                query.equals(symbol)
                                        ? new FactValue.AddressValue(
                                                UInt64.fromBits(512), AddressSpace.TEXT_RELATIVE)
                                        : null);
        FactReport dependencies =
                CombinedFactReport.merge(request, PRODUCER, List.of(layoutReport, symbolReport));
        byte[] rawImage = imageBytes(256, 0x5a);
        ArtifactSource compressed = compressedRawImageSource(rawImage, false);
        long rootSize = sourceSize(compressed);
        PreparationOutcome.Ready prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(compressed)));
        try (PreparedResources owner = prepared.resources()) {
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, image, dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(SourceState.READY, report.sources().get(0).state());
            assertEquals(rootSize, report.sources().get(0).sourceByteCount().toBits());
            assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
            assertEquals(
                    "static.object_out_of_range",
                    report.result(object).attempts().get(0).reason().value());
            FactAttempt.FromSource attempt =
                    assertInstanceOf(
                            FactAttempt.FromSource.class, report.result(object).attempts().get(0));
            ViewProvenance.SingleSourcePath lineage =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            attempt.viewProvenance().orElseThrow());
            assertEquals(
                    ArtifactConversionOperation.GZIP_DECOMPRESS,
                    lineage.steps().get(0).operation());
            assertTrue(report.result(object).candidates().isEmpty());
        }
    }

    /** Checks resource faults and cancellation produce no partial candidates. */
    @Test
    void preparedStaticDataMapsResourceFaultAndCancellationWithoutPartialCandidates()
            throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        byte[] bytes = imageBytes(256, 0x5a);
        ArtifactSource source = byteSource(bytes);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        bytes.length);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        bytes.length);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolSystemMap(source)))
                        .report();
        FactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();

        for (PreparedResourcesAccess.ReadFaultKind faultKind :
                List.of(
                        PreparedResourcesAccess.ReadFaultKind.RESOURCE,
                        PreparedResourcesAccess.ReadFaultKind.CANCELLED)) {
            SyntheticPreparedImage synthetic = syntheticImage(bytes, faultKind);
            try (PreparedResources owner = synthetic.owner()) {
                Arm64Image image = synthetic.image();
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                if (faultKind == PreparedResourcesAccess.ReadFaultKind.RESOURCE) {
                    ExtractionOutcome.Failed<ProviderFactReport> failed =
                            assertInstanceOf(
                                    ExtractionOutcome.Failed.class,
                                    outcome,
                                    () -> outcomeText(outcome));
                    assertEquals(FailureStage.RESOURCE, failed.stage());
                    assertEquals("resource.scratch_failed", failed.failure().detailCode().value());
                } else {
                    ExtractionOutcome.Cancelled<ProviderFactReport> cancelled =
                            assertInstanceOf(
                                    ExtractionOutcome.Cancelled.class,
                                    outcome,
                                    () -> outcomeText(outcome));
                    assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason());
                }
            }
        }

        SyntheticPreparedImage outOfMemory = syntheticImage(bytes, null, true);
        try (PreparedResources owner = outOfMemory.owner()) {
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, outOfMemory.image(), dependencies, UInt64.fromBits(0));
            ExtractionOutcome.Failed<ProviderFactReport> failed =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class, outcome, () -> outcomeText(outcome));
            assertEquals(FailureStage.RESOURCE, failed.stage());
            assertEquals("resource.allocation_failed", failed.failure().detailCode().value());
        }

        SyntheticPreparedImage convertedReadFault = syntheticConvertedReadFaultImage(bytes);
        try (PreparedResources owner = convertedReadFault.owner()) {
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.extractStaticData(
                            request, convertedReadFault.image(), dependencies, UInt64.fromBits(0));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class, outcome, () -> outcomeText(outcome));
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            FactQuery.InitializedObject object =
                    (FactQuery.InitializedObject) request.queries().get(2);
            assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
            assertEquals(FactState.FAILED, report.result(object).state());
            FactAttempt.FromSource sourceAttempt =
                    assertInstanceOf(
                            FactAttempt.FromSource.class, report.result(object).attempts().get(0));
            ViewProvenance.SingleSourcePath lineage =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            sourceAttempt.viewProvenance().orElseThrow());
            assertEquals(
                    ArtifactConversionOperation.GZIP_DECOMPRESS,
                    lineage.steps().get(0).operation());
            assertTrue(report.result(object).candidates().isEmpty());
        }

        SyntheticPreparedImage preInterrupted = syntheticImage(bytes, null);
        try (PreparedResources owner = preInterrupted.owner()) {
            Thread.currentThread().interrupt();
            try {
                ExtractionOutcome<ProviderFactReport> outcome =
                        KernelExtractors.extractStaticData(
                                request, preInterrupted.image(), dependencies, UInt64.fromBits(0));
                ExtractionOutcome.Cancelled<ProviderFactReport> cancelled =
                        assertInstanceOf(
                                ExtractionOutcome.Cancelled.class,
                                outcome,
                                () -> outcomeText(outcome));
                assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason());
            } finally {
                Thread.interrupted();
            }
        }
    }

    /** Checks direct and analyzer paths read images and objects beyond former size limits. */
    @Test
    void directAndAnalyzerReadLargeImageAndObjectPastFormerLimits() {
        AnalysisRequest request = objectRequest("init_large", "large");
        LayoutType.IntegerType byteType = new LayoutType.IntegerType(8, false);
        LayoutType nestedType = byteType;
        for (int depth = 0; depth < 20; depth++) {
            LayoutMember nestedMember =
                    new LayoutMember("child", UInt64.fromBits(0), 0, nestedType);
            nestedType =
                    new LayoutType.StructType(
                            "nested_" + depth, UInt64.fromBits(1), List.of(nestedMember));
        }
        List<LayoutMember> members = new ArrayList<>(4097);
        for (int index = 0; index < 4097; index++) {
            LayoutType type =
                    index == 1
                            ? new LayoutType.ArrayType(byteType, 65)
                            : index == 2 ? nestedType : byteType;
            long offset = index == 4096 ? OBJECT_SIZE - 1 : index;
            members.add(new LayoutMember("field_" + index, UInt64.fromBits(offset), 0, type));
        }
        LayoutType.StructType layout =
                new LayoutType.StructType("large", UInt64.fromBits(OBJECT_SIZE), members);
        ArtifactSource image = largeBootSource(PAYLOAD_SIZE + 4096L);
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        image,
                        new ProbeSpec.BtfStructLayout("large"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        image,
                        new ProbeSpec.SymbolAddress("init_large", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(
                                UInt64.fromBits(IMAGE_OFFSET), AddressSpace.TEXT_RELATIVE),
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT);

        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(request, TestSources.rawInput(image, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolAndroidBoot(image)))
                        .report();
        CombinedFactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        ExtractionOutcome<ProviderFactReport> directOutcome =
                KernelExtractors.staticData()
                        .extract(
                                request,
                                TestSources.staticBoot(
                                        image, UInt64.fromBits(0), dependencies));
        assertInstanceOf(
                ExtractionOutcome.Completed.class, directOutcome, () -> outcomeText(directOutcome));
        ProviderFactReport direct =
                ((ExtractionOutcome.Completed<ProviderFactReport>) directOutcome).report();
        CombinedFactReport merged =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(
                                        request, List.of(btfReport, symbolReport, direct)))
                        .report();

        ExtractionOutcome<CombinedFactReport> analyzedOutcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(),
                        List.of(
                                new ProviderCall<>(
                                        btf, TestSources.rawInput(image, BtfTarget.AARCH64_LE)),
                                new ProviderCall<>(symbols, TestSources.symbolAndroidBoot(image)),
                                new ProviderCall<>(
                                        KernelExtractors.staticData(),
                                        TestSources.staticBoot(
                                                image, UInt64.fromBits(0), dependencies))));
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                analyzedOutcome,
                () -> outcomeText(analyzedOutcome));
        CombinedFactReport analyzed =
                ((ExtractionOutcome.Completed<CombinedFactReport>) analyzedOutcome).report();
        FactQuery.InitializedObject object =
                (FactQuery.InitializedObject)
                        request.queries().stream()
                                .filter(query -> query instanceof FactQuery.InitializedObject)
                                .findFirst()
                                .orElseThrow();
        FactValue.InitializedObjectValue directValue =
                direct.result(object).candidates().get(0).value();
        FactValue.InitializedObjectValue analyzedValue =
                analyzed.result(object).candidates().get(0).value();
        assertEquals(directValue, analyzedValue);
        assertEquals(directValue, merged.result(object).candidates().get(0).value());
        assertEquals(OBJECT_SIZE, directValue.value().byteSize().toBits());
        assertEquals(4097, directValue.value().members().size());
        assertEquals(
                65,
                ((InitializedValue.ArrayValue)
                                ((MemberResult.Value) directValue.value().members().get(1).read())
                                        .value())
                        .elements()
                        .size());
    }

    /** Checks cleanup and source-failure ownership in direct and analyzer paths. */
    @Test
    void directAndAnalyzerPreserveScratchResourceCleanupAndSourceFailureOwners() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        LayoutType.IntegerType byteType = new LayoutType.IntegerType(8, false);
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(new LayoutMember("byte", UInt64.fromBits(0), 0, byteType)));
        ArtifactSource source = compressedBootSource(false, false);
        KernelEvidenceProvider<BtfInput> btf =
                provider(
                        ProviderKind.BTF,
                        source,
                        new ProbeSpec.BtfStructLayout("small"),
                        new FactValue.StructLayoutValue(layout),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols =
                provider(
                        ProviderKind.SYMBOL,
                        source,
                        new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                        new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT);
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                btf.extract(
                                        request, TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                symbols.extract(request, TestSources.symbolAndroidBoot(source)))
                        .report();
        CombinedFactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();

        AtomicInteger cleanupCalls = new AtomicInteger();
        List<ScratchImageFaults> faults =
                List.of(
                        new ScratchImageFaults() {
                            /** Injects a scratch resource creation failure. */
                            @Override
                            public void beforeCreate() {
                                throw injected("scratch.create_failed");
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects a scratch append failure. */
                            @Override
                            public void beforeAppend() {
                                throw injected("scratch.write_failed");
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects a scratch read failure. */
                            @Override
                            public void beforeRead() {
                                throw injected("scratch.read_failed");
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects an additional scratch append failure. */
                            @Override
                            public void beforeAppend() {
                                throw injected("scratch.space_exhausted");
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects another append failure during cleanup coverage. */
                            @Override
                            public void beforeAppend() {
                                throw injected("scratch.write_failed");
                            }

                            /** Injects a scratch deletion failure. */
                            @Override
                            public void beforeDelete() {
                                cleanupCalls.incrementAndGet();
                                throw new java.io.UncheckedIOException(new IOException("delete"));
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects an additional scratch deletion failure. */
                            @Override
                            public void beforeDelete() {
                                cleanupCalls.incrementAndGet();
                                throw new java.io.UncheckedIOException(new IOException("delete"));
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects a scratch read failure in the next resource case. */
                            @Override
                            public void beforeRead() {
                                Thread.currentThread().interrupt();
                            }

                            /** Injects a deletion failure in the next cleanup case. */
                            @Override
                            public void beforeDelete() {
                                cleanupCalls.incrementAndGet();
                                throw new java.io.UncheckedIOException(new IOException("delete"));
                            }
                        },
                        new ScratchImageFaults() {
                            /** Injects a read failure in the final resource case. */
                            @Override
                            public void beforeRead() {
                                Thread.currentThread().interrupt();
                            }
                        });
        FailureStage[] stages = {
            FailureStage.RESOURCE,
            FailureStage.RESOURCE,
            FailureStage.RESOURCE,
            FailureStage.RESOURCE,
            FailureStage.CLEANUP,
            FailureStage.CLEANUP,
            FailureStage.CLEANUP,
            null
        };
        String[] failureReasons = {
            "resource.scratch_failed",
            "resource.scratch_failed",
            "resource.scratch_failed",
            "resource.scratch_failed",
            "scratch.write_failed",
            "static.cleanup_failed",
            "static.cleanup_failed",
            null
        };
        for (int index = 0; index < faults.size(); index++) {
            ScratchImageFaults fault = faults.get(index);
            FaultingStaticProvider staticProvider = new FaultingStaticProvider(fault);
            StaticDataInput.AndroidBootWithFacts bound =
                    TestSources.staticBoot(
                            source, UInt64.fromBits(0), dependencies);
            try {
                ExtractionOutcome<ProviderReport> direct = staticProvider.runRaw(request, bound);
                if (index == 7)
                    assertInstanceOf(
                            ExtractionOutcome.Cancelled.class, direct, () -> outcomeText(direct));
                else assertFailureStage(stages[index], direct);
                if (index >= 6) assertTrue(Thread.interrupted());
                ExtractionOutcome<CombinedFactReport> analyzed =
                        PreparedAnalyzerTestSupport.analyze(
                                request,
                                List.of(),
                                List.of(
                                        new ProviderCall<>(
                                                btf,
                                                TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                                        new ProviderCall<>(
                                                symbols, TestSources.symbolAndroidBoot(source)),
                                        new ProviderCall<>(staticProvider, bound)));
                if (index == 7) assertInstanceOf(ExtractionOutcome.Cancelled.class, analyzed);
                else if (stages[index] == FailureStage.RESOURCE) {
                    assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                    CombinedFactReport report =
                            ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                    assertEquals(ProviderTerminalState.FAILED, report.attempts().get(2).terminal());
                    assertEquals(failureReasons[index], report.attempts().get(2).reason().value());
                    assertEquals(
                            FactState.FAILED,
                            report.result((FactQuery.InitializedObject) request.queries().get(2))
                                    .state());
                } else assertFailureStage(stages[index], analyzed);
                if (index >= 6) assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        }
        assertEquals(6, cleanupCalls.get());

        for (boolean contract : List.of(false, true)) {
            ArtifactSource failedSource = compressedBootSource(true, contract);
            KernelEvidenceProvider<BtfInput> localBtf =
                    provider(
                            ProviderKind.BTF,
                            failedSource,
                            new ProbeSpec.BtfStructLayout("small"),
                            new FactValue.StructLayoutValue(layout),
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF);
            KernelEvidenceProvider<SymbolInput> localSymbols =
                    provider(
                            ProviderKind.SYMBOL,
                            failedSource,
                            new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                            new FactValue.AddressValue(
                                    UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                            SourceKind.ANDROID_BOOT,
                            DetectedFormat.ANDROID_BOOT);
            ProviderFactReport localBtfReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    localBtf.extract(
                                            request,
                                            TestSources.rawInput(failedSource, BtfTarget.AARCH64_LE)))
                            .report();
            ProviderFactReport localSymbolReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    localSymbols.extract(
                                            request, TestSources.symbolAndroidBoot(failedSource)))
                            .report();
            CombinedFactReport localDependencies =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.merge(
                                            request, List.of(localBtfReport, localSymbolReport)))
                            .report();
            FaultingStaticProvider noFault =
                    new FaultingStaticProvider(new ScratchImageFaults() {});
            ExtractionOutcome<ProviderFactReport> direct =
                    noFault.extract(
                            request,
                            TestSources.staticBoot(
                                    failedSource, UInt64.fromBits(0), localDependencies));
            ExtractionOutcome<CombinedFactReport> analyzed =
                    PreparedAnalyzerTestSupport.analyze(
                            request,
                            List.of(),
                            List.of(
                                    new ProviderCall<>(
                                            localBtf,
                                            TestSources.rawInput(failedSource, BtfTarget.AARCH64_LE)),
                                    new ProviderCall<>(
                                            localSymbols,
                                            TestSources.symbolAndroidBoot(failedSource)),
                                    new ProviderCall<>(
                                            noFault,
                                            TestSources.staticBoot(
                                                    failedSource,
                                                    UInt64.fromBits(0),
                                                    localDependencies))));
            if (contract) {
                assertSourceContractFailure(direct);
                assertSourceContractFailure(analyzed);
            } else {
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, direct, () -> outcomeText(direct));
                ProviderFactReport directReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) direct).report();
                SourceAttempt directSource = directReport.sources().get(0);
                assertEquals(SourceState.READ_FAILED, directSource.state());
                assertFalse(
                        directReport
                                .result((FactQuery.InitializedObject) request.queries().get(2))
                                .usable());
                assertInstanceOf(
                        ExtractionOutcome.Completed.class, analyzed, () -> outcomeText(analyzed));
                CombinedFactReport analyzedReport =
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                assertEquals(SourceState.READ_FAILED, analyzedReport.sources().get(2).state());
                assertFalse(
                        analyzedReport
                                .result((FactQuery.InitializedObject) request.queries().get(2))
                                .usable());
            }
        }
    }

    /** Checks direct and analyzer decoding for gzip and legacy LZ4 images. */
    @Test
    void directAndAnalyzerDecodeGzipAndLegacyLz4Images() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        LayoutType.StructType layout =
                new LayoutType.StructType(
                        "small",
                        UInt64.fromBits(1),
                        List.of(
                                new LayoutMember(
                                        "byte",
                                        UInt64.fromBits(0),
                                        0,
                                        new LayoutType.IntegerType(8, false))));
        for (boolean lz4 : List.of(false, true)) {
            ArtifactSource source = compressedBootSource(lz4);
            long sourceSize = sourceSize(source);
            KernelEvidenceProvider<BtfInput> btf =
                    provider(
                            ProviderKind.BTF,
                            source,
                            new ProbeSpec.BtfStructLayout("small"),
                            new FactValue.StructLayoutValue(layout),
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            sourceSize);
            KernelEvidenceProvider<SymbolInput> symbols =
                    provider(
                            ProviderKind.SYMBOL,
                            source,
                            new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                            new FactValue.AddressValue(
                                    UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                            SourceKind.ANDROID_BOOT,
                            DetectedFormat.ANDROID_BOOT,
                            sourceSize);
            ProviderFactReport btfReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    btf.extract(
                                            request,
                                            TestSources.rawInput(source, BtfTarget.AARCH64_LE)))
                            .report();
            ProviderFactReport symbolReport =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    symbols.extract(request, TestSources.symbolAndroidBoot(source)))
                            .report();
            CombinedFactReport dependencies =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    KernelExtractors.merge(
                                            request, List.of(btfReport, symbolReport)))
                            .report();
            ExtractionOutcome<ProviderFactReport> directOutcome =
                    KernelExtractors.staticData()
                            .extract(
                                    request,
                                    TestSources.staticBoot(
                                            source, UInt64.fromBits(0), dependencies));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    directOutcome,
                    () -> outcomeText(directOutcome));
            ProviderFactReport direct =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) directOutcome).report();
            FactQuery.InitializedObject query =
                    (FactQuery.InitializedObject) request.queries().get(2);
            SourceAttempt directSource = direct.sources().get(0);
            assertEquals(SourceState.READY, directSource.state(), directSource::toString);
            assertSame(direct.attempts().get(0), directSource.providerAttempt());
            assertTrue(
                    direct.result(query).candidates().get(0).evidence().stream()
                            .allMatch(evidence -> evidence.source() == directSource));

            PreparationOutcome.Ready prepared =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.androidBoot(source)));
            try (PreparedResources owner = prepared.resources()) {
                Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
                ExtractionOutcome<ProviderFactReport> preparedOutcome =
                        KernelExtractors.extractStaticData(
                                request, image, dependencies, UInt64.fromBits(0));
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        preparedOutcome,
                        () -> outcomeText(preparedOutcome));
                ProviderFactReport preparedReport =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) preparedOutcome)
                                .report();
                assertEquals(
                        direct.result(query).candidates().get(0).value(),
                        preparedReport.result(query).candidates().get(0).value());
                SourceAttempt preparedSource = preparedReport.sources().get(0);
                assertEquals(SourceKind.ANDROID_BOOT, preparedSource.sourceKind());
                assertEquals(sourceSize, preparedSource.sourceByteCount().toBits());
                assertEquals(DetectedFormat.ANDROID_BOOT, preparedSource.detectedFormat());
                assertTrue(
                        preparedReport.result(query).candidates().get(0).evidence().stream()
                                .allMatch(evidence -> evidence.source() == preparedSource));
                EvidenceLocation.ViewAndLeaf location =
                        assertInstanceOf(
                                EvidenceLocation.ViewAndLeaf.class,
                                preparedReport
                                        .result(query)
                                        .candidates()
                                        .get(0)
                                        .evidence()
                                        .get(0)
                                        .location());
                assertInstanceOf(EvidenceLocation.InitializedObject.class, location.viewLocation());
                assertSame(preparedSource, location.source());
                EvidenceLocation.ArtifactByteRange compressedContainer =
                        assertInstanceOf(
                                EvidenceLocation.ArtifactByteRange.class, location.leafLocation());
                assertEquals(4096L, compressedContainer.offset().toBits());
                assertEquals(sourceSize - 4096L, compressedContainer.length().toBits());
                CoordinateMapping.ContainerRangeOnly containerMapping =
                        assertInstanceOf(
                                CoordinateMapping.ContainerRangeOnly.class,
                                location.provenance()
                                                instanceof ViewProvenance.SingleSourcePath path
                                        ? path.steps().get(path.steps().size() - 1).mapping()
                                        : null);
                assertEquals(sourceSize - 4096L, containerMapping.inputLength().toBits());
            }

            ExtractionOutcome<CombinedFactReport> analyzedOutcome =
                    PreparedAnalyzerTestSupport.analyze(
                            request,
                            List.of(),
                            List.of(
                                    new ProviderCall<>(
                                            btf, TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                                    new ProviderCall<>(
                                            symbols, TestSources.symbolAndroidBoot(source)),
                                    new ProviderCall<>(
                                            KernelExtractors.staticData(),
                                            TestSources.staticBoot(
                                                    source, UInt64.fromBits(0), dependencies))));
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    analyzedOutcome,
                    () -> outcomeText(analyzedOutcome));
            CombinedFactReport analyzed =
                    ((ExtractionOutcome.Completed<CombinedFactReport>) analyzedOutcome).report();
            FactValue directValue = direct.result(query).candidates().get(0).value();
            assertEquals(directValue, analyzed.result(query).candidates().get(0).value());
            assertEquals(SourceState.READY, analyzed.sources().get(2).state());
        }
    }

    /** Pairs the prepared resource owner with its ARM64 image view. */
    private record SyntheticPreparedImage(PreparedResources owner, Arm64Image image) {}

    /** Provides a static-data test provider with configurable scratch image faults. */
    private record FaultingStaticProvider(ScratchImageFaults faults)
            implements KernelEvidenceProvider<StaticDataInput> {
        /** Returns the configured static-data provider kind. */
        @Override
        public ProviderKind kind() {
            return ProviderKind.STATIC_DATA;
        }

        /** Reports whether a static-data query is supported for the input. */
        @Override
        public boolean supports(FactQuery<?> query, StaticDataInput input) {
            return query instanceof FactQuery.InitializedObject;
        }

        /** Returns the static-data provider outcome for the input. */
        @Override
        public ExtractionOutcome<ProviderFactReport> extract(
                AnalysisRequest request, StaticDataInput input) {
            if (!(input instanceof StaticDataInput.AndroidBootWithFacts bound))
                throw new IllegalArgumentException("analyzer must bind dependencies first");
            ExtractionOutcome<ProviderReport> outcome = runRaw(request, bound);
            if (outcome instanceof ExtractionOutcome.Completed<ProviderReport>)
                return KernelExtractors.staticData().extract(request, bound);
            if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
                return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
            if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
                return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
            return new ExtractionOutcome.Cancelled<>(
                    ((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
        }

        /** Runs the raw static-data provider against bound Android boot input and facts. */
        ExtractionOutcome<ProviderReport> runRaw(
                AnalysisRequest request, StaticDataInput.AndroidBootWithFacts bound) {
            ExtractionLimits limits = StandardLimits.INSTANCE.getBtf();
            return StaticDataExtractionCoordinator.INSTANCE.extract(
                    AnalysisRequestAdapter.toLegacy(request),
                    bound,
                    limits,
                    () ->
                            BuildIdentityProvider.INSTANCE.current(
                                    StaticDataStreamingScaleTest.class.getClassLoader()),
                    faults);
        }
    }
}
