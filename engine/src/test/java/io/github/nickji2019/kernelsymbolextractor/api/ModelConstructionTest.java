package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolInput;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ModelConstructionTest {
    @Test void codeRangeAndImageMappingRejectUnalignedOrWrappedValues() {
        ArtifactSource source = () -> { throw new java.io.IOException("unused"); };
        assertThrows(ModelConstructionException.class,
                () -> new CodeInput.Arm64Image(source, UInt64.fromBits(1)));
        assertThrows(ModelConstructionException.class,
                () -> new CodeRange(UInt64.fromBits(4), UInt64.fromBits(4)));
        assertThrows(ModelConstructionException.class,
                () -> new CodeRange(UInt64.fromBits(1), UInt64.fromBits(8)));
        assertEquals(1, new CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)).wordCount());
    }

    @Test void publicCodeDtoRejectsBadRegisterMemoryAndInstructionPc() {
        Aarch64Instruction.Register base = new Aarch64Instruction.Register(0,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
                Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none());
        assertThrows(ModelConstructionException.class, () -> new Aarch64Instruction.Register(31,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
                Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none()));
        assertThrows(ModelConstructionException.class, () -> new Aarch64Instruction.Memory(base,
                java.util.Optional.empty(), 0, Aarch64Instruction.Addressing.OFFSET, true));
        Aarch64Instruction instruction = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.MRS, List.of(base));
        assertThrows(ModelConstructionException.class, () -> new CodeWordRecord(UInt64.fromBits(68),
                UInt64.fromBits(68), 0xd5384100,
                new CodeWordRecord.Decode.Recognized(instruction)));
    }

    private static FactRequirement fact(String key) {
        return new FactRequirement(key, new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                true, List.of(new ProbeSpec.BtfMemberOffset("foo", List.of("bar"))),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
    }

    @Test void validatesExactCallerFactKeyBoundaries() {
        assertThrows(ModelConstructionException.class, () -> fact(""));
        assertEquals(1, fact("a").key().getBytes(StandardCharsets.UTF_8).length);
        assertEquals(128, fact("x".repeat(128)).key().getBytes(StandardCharsets.UTF_8).length);
        assertThrows(ModelConstructionException.class, () -> fact("x".repeat(129)));
        assertThrows(ModelConstructionException.class, () -> fact("\uD800"));
        assertNotEquals(fact("A"), fact("a"));
        assertNotEquals(fact("\u00E9"), fact("e\u0301"));
    }

    @Test void rejectsDuplicateKeysAndCopiesFactList() {
        assertThrows(ModelConstructionException.class,
                () -> new ExtractionRequestSet(List.of(fact("one"), fact("one"))));
        ArrayList<FactRequirement> facts = new ArrayList<>(List.of(fact("one")));
        ExtractionRequestSet request = new ExtractionRequestSet(facts);
        facts.clear();
        assertEquals(1, request.facts().size());
        assertThrows(UnsupportedOperationException.class, () -> request.facts().clear());
    }

    @Test void policyMinimumHasReviewedBoundary() {
        assertThrows(ModelConstructionException.class,
                () -> new VerificationPolicy.RequireIndependentFamilies(0));
        assertEquals(1, new VerificationPolicy.RequireIndependentFamilies(1).minimum());
        assertEquals(5, new VerificationPolicy.RequireIndependentFamilies(5).minimum());
        assertThrows(ModelConstructionException.class,
                () -> new VerificationPolicy.RequireIndependentFamilies(6));
        assertThrows(ModelConstructionException.class,
                () -> new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.DERIVED, 2));
    }

    @Test void nullFieldsAndElementsHaveTypedConstructionFailure() {
        assertEquals(ModelConstructionException.Reason.NULL_FIELD,
                assertThrows(ModelConstructionException.class,
                    () -> new ExtractionRequestSet(null)).reason());
        ArrayList<FactRequirement> facts = new ArrayList<>();
        facts.add(null);
        assertEquals(ModelConstructionException.Reason.NULL_ELEMENT,
                assertThrows(ModelConstructionException.class,
                    () -> new ExtractionRequestSet(facts)).reason());
    }

    @Test void symbolInputsKeepSourceKindsAndRejectUnsupportedCoordinates() {
        ArtifactSource source = () -> null;
        assertSame(source, new SymbolInput.SystemMap(source).source());
        assertSame(source, new SymbolInput.KallsymsText(source,
                AddressSpace.STATIC_VIRTUAL).source());
        assertSame(source, new SymbolInput.ProcKallsyms(source).source());
        assertSame(source, new SymbolInput.AndroidBoot(source).source());
        assertSame(source, new SymbolInput.Arm64Image(source).source());
        assertSame(source, new SymbolInput.Vmlinux(source).source());
        assertThrows(ModelConstructionException.class,
                () -> new SymbolInput.SystemMap(null));
        assertThrows(ModelConstructionException.class,
                () -> new SymbolInput.KallsymsText(source, AddressSpace.PHYSICAL));
        assertThrows(ModelConstructionException.class,
                () -> new SymbolInput.KallsymsText(source, AddressSpace.TEXT_RELATIVE));
    }

    @Test void sourceStatesRespectBtfMaterialAndUnknownLengthBoundary() {
        for (SourceState state : List.of(SourceState.SYMBOL_ABSENT,
                SourceState.SYMBOL_AMBIGUOUS, SourceState.REDACTED, SourceState.DENIED)) {
            assertThrows(ModelConstructionException.class, () -> new BtfMaterial(
                    SourceKind.RAW_BTF, DetectedFormat.UNKNOWN, BtfTarget.AARCH64_LE,
                    state, new StableCode("symbol.unavailable"), UInt64.fromBits(0),
                    List.of(), null));
        }
        assertNull(new SourceReport(SourceKind.PROC_KALLSYMS, DetectedFormat.UNKNOWN,
                SourceState.DENIED, null, new StableCode("input.denied"),
                List.of(), List.of()).sourceByteCount());
        assertThrows(ModelConstructionException.class, () -> new SourceReport(
                SourceKind.PROC_KALLSYMS, DetectedFormat.UNKNOWN, SourceState.READY,
                null, new StableCode("symbol.ready"), List.of(), List.of()));
    }
}
