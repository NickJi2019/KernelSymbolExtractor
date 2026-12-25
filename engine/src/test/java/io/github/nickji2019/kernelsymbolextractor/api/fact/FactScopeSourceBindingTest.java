package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SectionRelativeAddress;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FactScopeSourceBindingTest {
    private static final VerificationPolicy ONE = ObjectReferenceFixtures.ONE;
    private static final ExtractorBuildIdentity PRODUCER = ObjectReferenceFixtures.PRODUCER;
    private static final EvidenceLocation LOCATION = ObjectReferenceFixtures.LOCATION;

    @Test void explicitScopesBindSourcesAndIdenticalFactNamesRemainSeparate() {
        FactScope imageScope = FactScope.kernelImage();
        FactScope moduleScope = FactScope.kernelModule("vendor_mod");
        FactQuery.TypeSize imageQuery = FactQuery.typeSize(imageScope, "cred", ONE);
        FactQuery.TypeSize moduleQuery = FactQuery.typeSize(moduleScope, "cred", ONE);
        assertNotEquals(imageQuery, moduleQuery);

        ProviderFactReport valid = report(moduleQuery, moduleScope);
        assertSame(moduleScope, valid.sources().get(0).scope());
        assertEquals(FactState.VALUE, valid.result(moduleQuery).state());
        assertThrows(ModelConstructionException.class, () -> report(moduleQuery, imageScope));
    }

    @Test void candidateEvidenceMustNameTheSameProviderSourceAndQueryKind() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", ONE);
        ProviderAttempt attempt = ObjectReferenceFixtures.provider(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED);
        SourceAttempt source = ObjectReferenceFixtures.source(attempt, query.scope(), SourceState.READY,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        EvidenceMethod wrongKind = new EvidenceMethod(ProviderKind.BTF, EvidenceFamily.TYPE_INFO,
                new StableCode("recipe.btf.member_offset"), Set.of(FactKind.MEMBER_OFFSET));
        assertThrows(ModelConstructionException.class, () -> new CandidateEvidence(FactKind.TYPE_SIZE,
                wrongKind, source, LOCATION, List.of()));

        EvidenceMethod wrongProvider = new EvidenceMethod(ProviderKind.SYMBOL, EvidenceFamily.SYMBOL_TABLE,
                new StableCode("recipe.symbol.type_size"), Set.of(FactKind.TYPE_SIZE));
        CandidateEvidence evidence = new CandidateEvidence(FactKind.TYPE_SIZE, wrongProvider, source,
                LOCATION, List.of());
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(
                new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactEntry<FactValue.OffsetValue> entry = new FactEntry<>(query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
        assertThrows(ModelConstructionException.class, () -> new ProviderFactReport(AnalysisRequest.of(query),
                PRODUCER, ProviderKind.BTF, List.of(entry), List.of(source), attempt));

        ProviderAttempt other = ObjectReferenceFixtures.provider(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED);
        assertThrows(ModelConstructionException.class, () -> new ProviderFactReport(AnalysisRequest.of(query),
                PRODUCER, ProviderKind.BTF, List.of(entry), List.of(source), other));
    }

    @Test void sectionRelativeSymbolsRetainSectionAndScopeContracts() {
        FactScope.KernelModule module = FactScope.kernelModule("vendor_mod");
        assertThrows(ModelConstructionException.class, () -> FactQuery.symbol(module, "init_task",
                AddressSpace.SECTION_RELATIVE, ONE));
        assertThrows(ModelConstructionException.class, () -> new FactQuery.SymbolNeighbor(module,
                UInt64.fromBits(0), AddressSpace.SECTION_RELATIVE, SymbolNeighborDirection.AFTER,
                SymbolFilter.any(), ONE));

        FactQuery.SymbolLookup query = FactQuery.sectionSymbol(module, "init_task", ".text",
                SymbolFilter.any(), ONE);
        FactValue.AddressValue wrongSection = new FactValue.AddressValue(
                new SectionRelativeAddress(".init.text", UInt64.fromBits(0x20)));
        assertThrows(ModelConstructionException.class, () -> symbolReport(query, wrongSection));

        FactValue.AddressValue matching = new FactValue.AddressValue(
                new SectionRelativeAddress(".text", UInt64.fromBits(0x20)));
        ProviderFactReport accepted = symbolReport(query, matching);
        assertEquals(matching, accepted.result(query).candidates().get(0).value());
        assertSame(accepted.sources().get(0),
                accepted.result(query).candidates().get(0).evidence().get(0).source());
    }

    @Test void failedSourceCannotSupportCandidateAndReadySiblingIsReferencedDirectly() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", ONE);
        ProviderAttempt attempt = ObjectReferenceFixtures.provider(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED);
        SourceAttempt failed = ObjectReferenceFixtures.source(attempt, query.scope(), SourceState.READ_FAILED,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        SourceAttempt ready = ObjectReferenceFixtures.source(attempt, query.scope(), SourceState.READY,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        assertThrows(ModelConstructionException.class, () -> new CandidateEvidence(FactKind.TYPE_SIZE,
                ObjectReferenceFixtures.method(ProviderKind.BTF, FactKind.TYPE_SIZE), failed,
                LOCATION, List.of()));
        CandidateEvidence evidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                ObjectReferenceFixtures.method(ProviderKind.BTF, FactKind.TYPE_SIZE), ready,
                LOCATION, List.of());
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(
                new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactEntry<FactValue.OffsetValue> valid = new FactEntry<>(query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
        ProviderFactReport report = new ProviderFactReport(AnalysisRequest.of(query), PRODUCER,
                ProviderKind.BTF, List.of(valid), List.of(failed, ready), attempt);
        assertSame(ready, report.result(query).candidates().get(0).evidence().get(0).source());
    }

    private static ProviderFactReport report(FactQuery.TypeSize query, FactScope sourceScope) {
        ProviderAttempt attempt = ObjectReferenceFixtures.provider(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED);
        SourceAttempt source = ObjectReferenceFixtures.source(attempt, sourceScope, SourceState.READY,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        CandidateEvidence evidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                ObjectReferenceFixtures.method(ProviderKind.BTF, FactKind.TYPE_SIZE), source, LOCATION, List.of());
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(
                new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        FactEntry<FactValue.OffsetValue> entry = new FactEntry<>(query,
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of()));
        return new ProviderFactReport(AnalysisRequest.of(query), PRODUCER, ProviderKind.BTF,
                List.of(entry), List.of(source), attempt);
    }

    private static ProviderFactReport symbolReport(FactQuery.SymbolLookup query, FactValue.AddressValue value) {
        ProviderAttempt attempt = ObjectReferenceFixtures.provider(ProviderKind.SYMBOL,
                ProviderTerminalState.COMPLETED);
        SourceAttempt source = ObjectReferenceFixtures.source(attempt, query.scope(), SourceState.READY,
                SourceKind.SYSTEM_MAP, DetectedFormat.SYMBOL_TEXT);
        CandidateEvidence evidence = new CandidateEvidence(FactKind.SYMBOL_LOOKUP,
                ObjectReferenceFixtures.method(ProviderKind.SYMBOL, FactKind.SYMBOL_LOOKUP), source,
                LOCATION, List.of());
        ValueCandidate<FactValue.AddressValue> candidate = new ValueCandidate<>(value,
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new ProviderFactReport(AnalysisRequest.of(query), PRODUCER, ProviderKind.SYMBOL,
                List.of(new FactEntry<>(query, new FactResult<>(FactState.VALUE, true,
                        List.of(candidate), List.of(), List.of()))), List.of(source), attempt);
    }
}
