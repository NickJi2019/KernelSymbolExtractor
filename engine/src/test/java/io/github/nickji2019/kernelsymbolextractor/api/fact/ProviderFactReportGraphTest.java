/*
 * Checks graph validation, recovery ownership, evidence retention, and iterative merging of
 * provider fact reports.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises validation and merge behavior for nested provider fact-report graphs. */
final class ProviderFactReportGraphTest {
    private static final VerificationPolicy ONE = ObjectReferenceFixtures.ONE;
    private static final ExtractorBuildIdentity PRODUCER = ObjectReferenceFixtures.PRODUCER;

    /**
     * Builds a layout report containing mapped recovery evidence with optional owner,
     * logical-range, and leaf-range defects.
     */
    private static ProviderFactReport mappedRecoveryReport(
            FactQuery.TypeSize query,
            boolean foreignOwner,
            boolean logicalMismatch,
            boolean leafOutOfBounds) {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        SourceState.PARTIAL,
                        new StableCode("btf.partial"),
                        UInt64.fromBits(249),
                        provider);
        SourceAttempt mappedOwner =
                foreignOwner
                        ? new SourceAttempt(
                                query.scope(),
                                SourceKind.ARM64_IMAGE,
                                DetectedFormat.ARM64_IMAGE,
                                SourceState.PARTIAL,
                                new StableCode("btf.partial"),
                                UInt64.fromBits(249),
                                provider)
                        : source;
        EvidenceLocation.ArtifactByteRange view =
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(84), UInt64.fromBits(12));
        EvidenceLocation.ArtifactByteRange leaf =
                new EvidenceLocation.ArtifactByteRange(
                        UInt64.fromBits(leafOutOfBounds ? 248 : 212), UInt64.fromBits(12));
        CoordinateMapping.Exact mapping =
                new CoordinateMapping.Exact(
                        UInt64.fromBits(128), UInt64.fromBits(0), UInt64.fromBits(121));
        ViewProvenance.SingleSourcePath provenance =
                new ViewProvenance.SingleSourcePath(
                        mappedOwner,
                        mappedOwner,
                        List.of(
                                new ViewProvenance.Conversion(
                                        ArtifactConversionOperation.IMAGE_BTF_SLICE,
                                        UInt64.fromBits(128),
                                        UInt64.fromBits(121),
                                        DetectedFormat.RAW_BTF,
                                        UInt64.fromBits(121),
                                        mapping)),
                        ViewTerminal.completed());
        EvidenceLocation.ViewAndLeaf mapped =
                new EvidenceLocation.ViewAndLeaf(view, leaf, provenance, mappedOwner);
        CheckedInterval logical =
                logicalMismatch
                        ? new CheckedInterval(UInt64.fromBits(85), UInt64.fromBits(97))
                        : new CheckedInterval(UInt64.fromBits(84), UInt64.fromBits(96));
        DamageRange damageRange = new DamageRange(logical, mapped);
        DamageObservation damage =
                new DamageObservation(
                        new StableCode("btf.unknown_suffix"), List.of(), List.of(damageRange));
        RecoveryEvidence evidence =
                new RecoveryEvidence(
                        ObjectReferenceFixtures.method(ProviderKind.BTF, query.factKind()),
                        source,
                        mapped,
                        RecoveryStatus.UNIQUENESS_UNRESOLVED);
        RecoveredCandidate<FactValue.OffsetValue> recovered =
                new RecoveredCandidate<>(
                        query,
                        new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                        evidence,
                        damage);
        FactAttempt attempt =
                new FactAttempt.FromSource(
                        query,
                        source,
                        FactAttempt.State.UNAVAILABLE,
                        new StableCode("btf.unknown_suffix"));
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(attempt),
                        List.of(),
                        List.of(),
                        List.of(recovered));
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                PRODUCER,
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                List.of(source),
                provider);
    }

    /** Creates a partial BTF source attempt associated with the requested query. */
    private static SourceAttempt partialSource(ProviderAttempt provider, FactQuery<?> query) {
        return new SourceAttempt(
                query.scope(),
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                SourceState.PARTIAL,
                new StableCode("fixture.partial"),
                UInt64.fromBits(64),
                provider);
    }

    /** Creates recovery evidence for the requested source, query, and status. */
    private static RecoveryEvidence recovery(
            SourceAttempt source, FactQuery<?> query, RecoveryStatus status) {
        return new RecoveryEvidence(
                ObjectReferenceFixtures.method(ProviderKind.BTF, query.factKind()),
                source,
                ObjectReferenceFixtures.LOCATION,
                status);
    }

    /** Creates an offset candidate linked to the supplied recovery evidence. */
    private static RecoveredCandidate<FactValue.OffsetValue> recovered(
            FactQuery.TypeSize query, RecoveryEvidence evidence) {
        return new RecoveredCandidate<>(
                query,
                new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE),
                evidence,
                new DamageObservation(
                        new StableCode("fixture.damage"),
                        List.of(),
                        List.of(
                                new DamageRange(
                                        new CheckedInterval(UInt64.fromBits(4), UInt64.fromBits(8)),
                                        new EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(4), UInt64.fromBits(4))))));
    }

    /** Copies a base offset result while attaching the supplied supporting results. */
    private static FactResult<FactValue.OffsetValue> withSupports(
            FactResult<FactValue.OffsetValue> base,
            FactQuery.TypeSize query,
            List<FactResult<FactValue.OffsetValue>> supportResults) {
        List<SupportingFact<?>> supports = new java.util.ArrayList<>();
        for (FactResult<FactValue.OffsetValue> result : supportResults)
            supports.add(new SupportingFact<>(query, result));
        return new FactResult<>(
                FactState.VALUE,
                true,
                base.candidates(),
                base.attempts(),
                base.diagnostics(),
                supports);
    }

    /** Creates an unsatisfied offset result with a diagnostic reason. */
    private static FactResult<FactValue.OffsetValue> failedResult(
            FactQuery.TypeSize query, String reason) {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.STATIC_DATA, ProviderTerminalState.FAILED);
        return new FactResult<>(
                FactState.FAILED,
                false,
                List.of(),
                List.of(
                        new FactAttempt.FromProvider(
                                query, provider, FactAttempt.State.FAILED, new StableCode(reason))),
                List.of());
    }

    /** Asserts that a list contains the expected object by reference identity. */
    private static void assertContainsIdentity(List<?> values, Object expected) {
        assertTrue(values.stream().anyMatch(value -> value == expected));
    }

    /** Builds a struct-layout report with the requested member sizes. */
    private static ProviderFactReport layoutReport(FactQuery.StructLayout query, long... sizes) {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        List<SourceAttempt> sources = new java.util.ArrayList<>();
        List<ValueCandidate<FactValue.StructLayoutValue>> candidates = new java.util.ArrayList<>();
        for (long size : sizes) {
            SourceAttempt source =
                    ObjectReferenceFixtures.source(
                            provider,
                            query.scope(),
                            SourceState.READY,
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF);
            sources.add(source);
            FactValue.StructLayoutValue value =
                    new FactValue.StructLayoutValue(
                            new LayoutType.StructType("cred", UInt64.fromBits(size), List.of()));
            CandidateEvidence evidence =
                    new CandidateEvidence(
                            FactKind.STRUCT_LAYOUT,
                            ObjectReferenceFixtures.method(
                                    ProviderKind.BTF, FactKind.STRUCT_LAYOUT),
                            source,
                            ObjectReferenceFixtures.LOCATION,
                            List.of());
            candidates.add(
                    new ValueCandidate<>(
                            value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence)));
        }
        FactResult<FactValue.StructLayoutValue> result =
                new FactResult<>(FactState.CONFLICT, true, candidates, List.of(), List.of());
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                PRODUCER,
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                sources,
                provider);
    }

    /** Builds a symbol report containing the supplied address for the requested query. */
    private static ProviderFactReport symbolReport(FactQuery.SymbolLookup query, long address) {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.SYMBOL, ProviderTerminalState.COMPLETED);
        SourceAttempt source =
                ObjectReferenceFixtures.source(
                        provider,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT);
        FactValue.AddressValue value =
                new FactValue.AddressValue(UInt64.fromBits(address), AddressSpace.TEXT_RELATIVE);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        FactKind.SYMBOL_LOOKUP,
                        ObjectReferenceFixtures.method(ProviderKind.SYMBOL, FactKind.SYMBOL_LOOKUP),
                        source,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.AddressValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactResult<FactValue.AddressValue> result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                PRODUCER,
                ProviderKind.SYMBOL,
                List.of(new FactEntry<>(query, result)),
                List.of(source),
                provider);
    }

    /** Creates a struct-layout result supported by the supplied type-size dependency result. */
    private static FactResult<FactValue.StructLayoutValue> emptySupported(
            FactQuery.StructLayout query,
            FactQuery.TypeSize dependencyQuery,
            FactResult<FactValue.OffsetValue> dependency) {
        return new FactResult<>(
                FactState.NO_CANDIDATE,
                false,
                List.of(),
                List.of(),
                List.of(),
                List.of(new SupportingFact<>(dependencyQuery, dependency)));
    }

    /**
     * Checks that merged reports retain nested supporting results and the original source identity.
     */
    @Test
    void combinedReportRetainsNestedSupportingFactResultsAndSourceIdentity() {
        FactQuery.StructLayout layout = FactQuery.structLayout("cred", ONE);
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, ONE);
        FactQuery.InitializedObject object = FactQuery.initializedObject("init_cred", "cred", ONE);

        ProviderFactReport btf = layoutReport(layout, 8, 16);
        ProviderFactReport symbols = symbolReport(symbol, 0x1000);
        FactResult<FactValue.StructLayoutValue> layoutResult = btf.result(layout);
        FactResult<FactValue.AddressValue> symbolResult = symbols.result(symbol);
        ProviderAttempt objectProvider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.STATIC_DATA, ProviderTerminalState.COMPLETED);
        FactResult<FactValue.InitializedObjectValue> objectResult =
                new FactResult<>(
                        FactState.CONFLICT,
                        false,
                        List.of(),
                        List.of(
                                new FactAttempt.FromProvider(
                                        object,
                                        objectProvider,
                                        FactAttempt.State.MISS,
                                        new StableCode("fixture.object_derived"))),
                        List.of(),
                        List.of(
                                new SupportingFact<>(layout, layoutResult),
                                new SupportingFact<>(symbol, symbolResult)));
        ProviderFactReport objectReport =
                new ProviderFactReport(
                        AnalysisRequest.of(object),
                        PRODUCER,
                        ProviderKind.STATIC_DATA,
                        List.of(new FactEntry<>(object, objectResult)),
                        List.of(),
                        objectProvider);

        assertContainsIdentity(objectReport.sources(), btf.sources().get(0));
        assertContainsIdentity(objectReport.sources(), symbols.sources().get(0));
        assertContainsIdentity(objectReport.attempts(), btf.attempts().get(0));
        assertContainsIdentity(objectReport.attempts(), symbols.attempts().get(0));

        CombinedFactReport finalReport =
                CombinedFactReport.merge(
                        AnalysisRequest.of(object), PRODUCER, List.of(objectReport));
        assertContainsIdentity(finalReport.sources(), btf.sources().get(0));
        assertContainsIdentity(finalReport.sources(), symbols.sources().get(0));
        assertContainsIdentity(finalReport.attempts(), btf.attempts().get(0));
        assertContainsIdentity(finalReport.attempts(), symbols.attempts().get(0));
        FactResult<FactValue.InitializedObjectValue> actual = finalReport.result(object);
        assertEquals(FactState.CONFLICT, actual.state());
        assertTrue(actual.candidates().isEmpty());
        assertFalse(actual.complete());
        assertEquals(
                List.of(layout, symbol),
                actual.supportingFacts().stream().map(SupportingFact::query).toList());
        assertEquals(layoutResult, actual.supportingFacts().get(0).result());
        assertEquals(symbolResult, actual.supportingFacts().get(1).result());
        assertEquals(FactState.CONFLICT, actual.supportingFacts().get(0).result().state());
        assertEquals(2, actual.supportingFacts().get(0).result().candidates().size());
        assertSame(
                btf.sources().get(0),
                actual.supportingFacts()
                        .get(0)
                        .result()
                        .candidates()
                        .get(0)
                        .evidence()
                        .get(0)
                        .source());
        assertSame(
                symbols.sources().get(0),
                actual.supportingFacts()
                        .get(1)
                        .result()
                        .candidates()
                        .get(0)
                        .evidence()
                        .get(0)
                        .source());
    }

    /**
     * Checks recovered image damage requires an owner-bound view and consistent logical and leaf
     * ranges.
     */
    @Test
    void recoveredImageDamageAcceptsOnlyOwnerBoundConsistentViewAndLeafRanges() {
        FactQuery.TypeSize query = FactQuery.typeSize("foo", ONE);
        ProviderFactReport valid = mappedRecoveryReport(query, false, false, false);
        assertEquals(FactState.PARTIAL, valid.result(query).state());
        assertEquals(1, valid.result(query).recoveredCandidates().size());

        assertThrows(
                ModelConstructionException.class,
                () -> mappedRecoveryReport(query, true, false, false));
        assertThrows(
                ModelConstructionException.class,
                () -> mappedRecoveryReport(query, false, true, false));
        assertThrows(
                ModelConstructionException.class,
                () -> mappedRecoveryReport(query, false, false, true));
    }

    /**
     * Checks a supporting graph can share an immutable subresult without flattening its nested
     * structure.
     */
    @Test
    void supportingGraphMayShareAnImmutableSubresultWithoutFlatteningIt() {
        FactQuery.TypeSize sharedQuery = FactQuery.typeSize("cred", ONE);
        FactResult<FactValue.OffsetValue> shared =
                ObjectReferenceFixtures.valueReport(
                                sharedQuery,
                                24,
                                ProviderKind.BTF,
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF)
                        .result(sharedQuery);
        FactQuery.StructLayout leftQuery = FactQuery.structLayout("left", ONE);
        FactQuery.StructLayout rightQuery = FactQuery.structLayout("right", ONE);
        FactResult<FactValue.StructLayoutValue> left =
                emptySupported(leftQuery, sharedQuery, shared);
        FactResult<FactValue.StructLayoutValue> right =
                emptySupported(rightQuery, sharedQuery, shared);
        FactQuery.InitializedObject topQuery =
                FactQuery.initializedObject("init_cred", "cred", ONE);
        FactResult<FactValue.InitializedObjectValue> top =
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        false,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(
                                new SupportingFact<>(leftQuery, left),
                                new SupportingFact<>(rightQuery, right)));

        assertSame(shared, top.supportingFacts().get(0).result().supportingFacts().get(0).result());
        assertSame(shared, top.supportingFacts().get(1).result().supportingFacts().get(0).result());
        assertEquals(
                shared, top.supportingFacts().get(0).result().supportingFacts().get(0).result());
        assertNotNull(topQuery);
    }

    /**
     * Checks failure, invalid, and conflict states aggregate by precedence while retaining
     * evidence.
     */
    @Test
    void hiddenFailureInvalidAndConflictAggregateByPriorityWithoutDroppingEvidence() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport valueReport =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        FactResult<FactValue.OffsetValue> conflict =
                CombinedFactReport.merge(
                                valueReport.request(),
                                PRODUCER,
                                List.of(
                                        valueReport,
                                        ObjectReferenceFixtures.valueReport(
                                                query,
                                                32,
                                                ProviderKind.SYMBOL,
                                                SourceKind.SYSTEM_MAP,
                                                DetectedFormat.SYMBOL_TEXT)))
                        .result(query);
        FactResult<FactValue.OffsetValue> failed = failedResult(query, "hidden.failed");
        FactResult<FactValue.OffsetValue> invalid =
                new FactResult<>(
                        FactState.INVALID,
                        false,
                        List.of(),
                        List.of(),
                        List.of(new StableCode("hidden.invalid")));
        FactResult<FactValue.OffsetValue> value = valueReport.result(query);

        FactResult<FactValue.OffsetValue> aggregated =
                withSupports(value, query, List.of(invalid, failed, conflict, value));
        FactResult<FactValue.OffsetValue> reversed =
                withSupports(value, query, List.of(value, conflict, failed, invalid));
        assertEquals(FactState.INVALID, aggregated.state());
        assertEquals(FactState.INVALID, reversed.state());
        assertFalse(aggregated.complete());
        assertFalse(aggregated.usable());
        assertEquals(1, aggregated.candidates().size());
        assertEquals(
                List.of("hidden.invalid"),
                aggregated.diagnostics().stream().map(StableCode::value).toList());
        assertTrue(
                aggregated.supportingFacts().stream()
                        .flatMap(item -> item.result().attempts().stream())
                        .anyMatch(attempt -> attempt.reason().value().equals("hidden.failed")));
        assertEquals(4, aggregated.supportingFacts().size());
        assertSame(
                valueReport.sources().get(0),
                aggregated.candidates().get(0).evidence().get(0).source());
        assertEquals(
                FactState.FAILED, withSupports(value, query, List.of(failed, conflict)).state());
        assertEquals(
                FactState.CONFLICT, withSupports(value, query, List.of(conflict, value)).state());
    }

    /** Checks iterative merging of deep support graphs preserves hidden state. */
    @Test
    void deepSupportingGraphMergesIterativelyAndKeepsHiddenState() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        FactResult<FactValue.OffsetValue> child = failedResult(query, "deep.failure");
        for (int index = 0; index < 12_000; index++)
            child =
                    new FactResult<>(
                            FactState.NO_CANDIDATE,
                            false,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(new SupportingFact<>(query, child)));
        ProviderAttempt owner =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        FactResult<FactValue.OffsetValue> root =
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        false,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new SupportingFact<>(query, child)));
        ProviderFactReport direct =
                new ProviderFactReport(
                        AnalysisRequest.of(query),
                        PRODUCER,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, root)),
                        List.of(),
                        owner);
        CombinedFactReport merged =
                CombinedFactReport.merge(direct.request(), PRODUCER, List.of(direct));
        assertEquals(FactState.FAILED, merged.result(query).state());
        int depth = 0;
        FactResult<?> cursor = merged.result(query);
        while (!cursor.supportingFacts().isEmpty()) {
            depth++;
            cursor = cursor.supportingFacts().get(0).result();
        }
        assertEquals(12_001, depth);
    }

    /** Checks top-level candidates cannot refer to a different provider’s source attempt. */
    @Test
    void topLevelCandidateCannotBorrowAnotherProvidersSource() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderAttempt owner =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        ProviderAttempt foreign =
                ObjectReferenceFixtures.provider(
                        ProviderKind.SYMBOL, ProviderTerminalState.COMPLETED);
        SourceAttempt foreignSource =
                ObjectReferenceFixtures.source(
                        foreign,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        ObjectReferenceFixtures.method(ProviderKind.BTF, FactKind.TYPE_SIZE),
                        foreignSource,
                        ObjectReferenceFixtures.LOCATION,
                        List.of());
        ValueCandidate<FactValue.OffsetValue> candidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(evidence));
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());

        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                AnalysisRequest.of(query),
                                PRODUCER,
                                ProviderKind.BTF,
                                List.of(new FactEntry<>(query, result)),
                                List.of(),
                                owner));
    }

    /** Checks top-level recovery uses the owner’s primary BTF source. */
    @Test
    void topLevelRecoveryMustUseTheOwnersPrimaryBtfSource() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderAttempt owner =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        ProviderAttempt foreign =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        SourceAttempt source = partialSource(foreign, query);
        RecoveryEvidence evidence = recovery(source, query, RecoveryStatus.UNIQUENESS_UNRESOLVED);
        RecoveredCandidate<FactValue.OffsetValue> recovered = recovered(query, evidence);
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(recovered));

        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                AnalysisRequest.of(query),
                                PRODUCER,
                                ProviderKind.BTF,
                                List.of(new FactEntry<>(query, result)),
                                List.of(),
                                owner));
    }

    /**
     * Checks a partial result may retain a locally unique recovery without requiring global
     * uniqueness.
     */
    @Test
    void partialResultMayRetainLocallyUniqueRecoveryWithoutGlobalUniqueness() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderAttempt owner =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        SourceAttempt source = partialSource(owner, query);
        RecoveredCandidate<FactValue.OffsetValue> recovered =
                recovered(query, recovery(source, query, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE));
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(new StableCode("btf.unknown_suffix")),
                        List.of(),
                        List.of(recovered));

        ProviderFactReport report =
                new ProviderFactReport(
                        AnalysisRequest.of(query),
                        PRODUCER,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, result)),
                        List.of(source),
                        owner);

        assertEquals(FactState.PARTIAL, report.result(query).state());
        assertEquals(
                RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE,
                report.result(query).recoveredCandidates().get(0).evidence().status());
    }

    /** Checks promotion requires one matching recovery entry on the same node and one promotion. */
    @Test
    void promotedRecoveryMustHaveOneSameNodeRecoveryEntryAndOnePromotion() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderAttempt owner =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        SourceAttempt source = partialSource(owner, query);
        RecoveryEvidence evidence =
                recovery(source, query, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE);
        FactValue.OffsetValue value =
                new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE);
        ValueCandidate<FactValue.OffsetValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactResult<FactValue.OffsetValue> missingRecovery =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());

        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                AnalysisRequest.of(query),
                                PRODUCER,
                                ProviderKind.BTF,
                                List.of(new FactEntry<>(query, missingRecovery)),
                                List.of(source),
                                owner));

        RecoveredCandidate<FactValue.OffsetValue> recovered = recovered(query, evidence);
        FactResult<FactValue.OffsetValue> matchedRecovery =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(recovered, recovered));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                AnalysisRequest.of(query),
                                PRODUCER,
                                ProviderKind.BTF,
                                List.of(new FactEntry<>(query, matchedRecovery)),
                                List.of(source),
                                owner));
    }

    /** Checks the iterative graph validator rejects identity cycles and accepts shared DAGs. */
    @Test
    void iterativeGraphValidatorRejectsIdentityCycleAndAcceptsSharedDag() {
        Object root = new Object();
        Object left = new Object();
        Object right = new Object();
        java.util.IdentityHashMap<Object, List<Object>> graph = new java.util.IdentityHashMap<>();
        graph.put(root, List.of(left, right));
        graph.put(left, List.of(right));
        graph.put(right, List.of());
        assertDoesNotThrow(() -> SupportingFact.validateAcyclicGraph(List.of(root), graph::get));

        graph.put(right, List.of(root));
        assertThrows(
                ModelConstructionException.class,
                () -> SupportingFact.validateAcyclicGraph(List.of(root), graph::get));
    }
}
