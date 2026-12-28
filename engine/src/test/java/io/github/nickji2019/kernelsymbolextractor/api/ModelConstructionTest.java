/*
 * Checks validation rules for public model constructors and their accepted input boundaries.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises constructor validation for requirements, policies, symbol inputs, and source states.
 */
final class ModelConstructionTest {
    /** Creates a type-size requirement keyed by the supplied fact name. */
    private static FactRequirement fact(String key) {
        return new FactRequirement(
                key,
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                true,
                List.of(new ProbeSpec.BtfMemberOffset("foo", List.of("bar"))),
                List.of(),
                new VerificationPolicy.RequireIndependentFamilies(1));
    }

    /** Checks exact caller-supplied fact-key boundaries. */
    @Test
    void validatesExactCallerFactKeyBoundaries() {
        assertThrows(ModelConstructionException.class, () -> fact(""));
        assertEquals(1, fact("a").key().getBytes(StandardCharsets.UTF_8).length);
        assertEquals(128, fact("x".repeat(128)).key().getBytes(StandardCharsets.UTF_8).length);
        assertThrows(ModelConstructionException.class, () -> fact("x".repeat(129)));
        assertThrows(ModelConstructionException.class, () -> fact("\uD800"));
        assertNotEquals(fact("A"), fact("a"));
        assertNotEquals(fact("\u00E9"), fact("e\u0301"));
    }

    /** Checks duplicate-key rejection and defensive copying of the fact list. */
    @Test
    void rejectsDuplicateKeysAndCopiesFactList() {
        assertThrows(
                ModelConstructionException.class,
                () -> new ExtractionRequestSet(List.of(fact("one"), fact("one"))));
        ArrayList<FactRequirement> facts = new ArrayList<>(List.of(fact("one")));
        ExtractionRequestSet request = new ExtractionRequestSet(facts);
        facts.clear();
        assertEquals(1, request.facts().size());
        assertThrows(UnsupportedOperationException.class, () -> request.facts().clear());
    }

    /** Checks the reviewed minimum-policy boundary. */
    @Test
    void policyMinimumHasReviewedBoundary() {
        assertThrows(
                ModelConstructionException.class,
                () -> new VerificationPolicy.RequireIndependentFamilies(0));
        assertEquals(1, new VerificationPolicy.RequireIndependentFamilies(1).minimum());
        assertEquals(5, new VerificationPolicy.RequireIndependentFamilies(5).minimum());
        assertThrows(
                ModelConstructionException.class,
                () -> new VerificationPolicy.RequireIndependentFamilies(6));
        assertThrows(
                ModelConstructionException.class,
                () -> new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.DERIVED, 2));
    }

    /** Checks typed construction failures for null fields and collection elements. */
    @Test
    void nullFieldsAndElementsHaveTypedConstructionFailure() {
        assertEquals(
                ModelConstructionException.Reason.NULL_FIELD,
                assertThrows(ModelConstructionException.class, () -> new ExtractionRequestSet(null))
                        .reason());
        ArrayList<FactRequirement> facts = new ArrayList<>();
        facts.add(null);
        assertEquals(
                ModelConstructionException.Reason.NULL_ELEMENT,
                assertThrows(
                                ModelConstructionException.class,
                                () -> new ExtractionRequestSet(facts))
                        .reason());
    }

    /** Checks symbol input source kinds and rejection of unsupported coordinates. */
    @Test
    void symbolInputsKeepSourceKindsAndRejectUnsupportedCoordinates() {
        ArtifactSource source = () -> null;
        var map = TestSources.systemMap(source);
        assertSame(map, new SymbolInput.SystemMap(map).source());
        var text = TestSources.kallsymsText(source, AddressSpace.STATIC_VIRTUAL);
        assertSame(text, new SymbolInput.KallsymsText(text, AddressSpace.STATIC_VIRTUAL).source());
        var proc = TestSources.procKallsyms(source);
        assertSame(proc, new SymbolInput.ProcKallsyms(proc).source());
        var boot = TestSources.androidBoot(source);
        assertSame(boot, new SymbolInput.AndroidBoot(boot).source());
        var image = TestSources.arm64Image(source);
        assertSame(image, new SymbolInput.Arm64Image(image).source());
        var elf = TestSources.elfVmlinux(source);
        assertSame(elf, new SymbolInput.Vmlinux(elf).source());
        assertThrows(ModelConstructionException.class, () -> TestSources.symbolSystemMap((ArtifactSource) null));
        assertThrows(
                ModelConstructionException.class,
                () -> TestSources.symbolKallsymsText(source, AddressSpace.PHYSICAL));
        assertThrows(
                ModelConstructionException.class,
                () -> TestSources.symbolKallsymsText(source, AddressSpace.TEXT_RELATIVE));
    }

    /** Checks source-state requirements for BTF material and unknown lengths. */
    @Test
    void sourceStatesRespectBtfMaterialAndUnknownLengthBoundary() {
        for (SourceState state :
                List.of(
                        SourceState.SYMBOL_ABSENT,
                        SourceState.SYMBOL_AMBIGUOUS,
                        SourceState.REDACTED,
                        SourceState.DENIED)) {
            assertThrows(
                    ModelConstructionException.class,
                    () ->
                            new BtfMaterial(
                                    SourceKind.RAW_BTF,
                                    DetectedFormat.UNKNOWN,
                                    BtfTarget.AARCH64_LE,
                                    state,
                                    new StableCode("symbol.unavailable"),
                                    UInt64.fromBits(0),
                                    List.of(),
                                    null));
        }
        assertNull(
                new SourceReport(
                                SourceKind.PROC_KALLSYMS,
                                DetectedFormat.UNKNOWN,
                                SourceState.DENIED,
                                null,
                                new StableCode("input.denied"),
                                List.of(),
                                List.of())
                        .sourceByteCount());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new SourceReport(
                                SourceKind.PROC_KALLSYMS,
                                DetectedFormat.UNKNOWN,
                                SourceState.READY,
                                null,
                                new StableCode("symbol.ready"),
                                List.of(),
                                List.of()));
    }
}
