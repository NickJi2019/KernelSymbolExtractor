/*
 * Checks model construction and stack-safe value semantics for large initialized-object and
 * evidence graphs.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises public model construction and deep initialized-object evidence graphs. */
final class InitializedObjectModelScaleTest {
    private static final FactQuery.InitializedObject QUERY =
            FactQuery.initializedObject("symbol", "node");
    private static final SourceAttempt SOURCE = source();

    /** Builds a nested initialized-object value with a leaf carrying the requested bits. */
    private static FactValue deepObject(long leafBits) {
        LayoutType layout = new LayoutType.IntegerType(8, false);
        InitializedValue value =
                new InitializedValue.IntegerValue(UInt64.fromBits(leafBits), 8, false);
        for (int depth = 0; depth < 1_025; depth++) {
            LayoutMember member = new LayoutMember("field", UInt64.fromBits(0), 0, layout);
            layout = new LayoutType.StructType("node", UInt64.fromBits(1), List.of(member));
            value =
                    new InitializedValue.StructValue(
                            "node",
                            UInt64.fromBits(1),
                            List.of(new MemberResult(member, new MemberResult.Value(value))));
        }
        return new FactValue.InitializedObjectValue(
                "symbol", "node", UInt64.fromBits(16), (InitializedValue.StructValue) value);
    }

    /** Builds a deeply nested support observation rooted at the supplied evidence location. */
    private static SupportObservation deepSupport(EvidenceLocation location) {
        FactQuery.StructLayout query = FactQuery.structLayout("node");
        EvidenceMethod method = method(FactKind.STRUCT_LAYOUT);
        SupportObservation support =
                new SupportObservation(
                        query,
                        new FactValue.StructLayoutValue(
                                new LayoutType.StructType("node", UInt64.fromBits(1), List.of())),
                        method,
                        location,
                        SOURCE,
                        List.of());
        for (int depth = 0; depth < 32; depth++)
            support =
                    new SupportObservation(
                            query,
                            new FactValue.StructLayoutValue(
                                    new LayoutType.StructType(
                                            "node", UInt64.fromBits(1), List.of())),
                            method,
                            location,
                            SOURCE,
                            List.of(support));
        return support;
    }

    /** Creates an evidence method of the requested fact kind. */
    private static EvidenceMethod method(FactKind kind) {
        return new EvidenceMethod(
                ProviderKind.BTF,
                EvidenceFamily.TYPE_INFO,
                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("fixture.btf"),
                java.util.Set.of(kind));
    }

    /** Creates a source attempt for initialized-object evidence fixtures. */
    private static SourceAttempt source() {
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        return ObjectReferenceFixtures.source(
                provider,
                FactScope.kernelImage(),
                SourceState.READY,
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF);
    }

    /**
     * Checks public layout and value models accept one more element than the former fixed limit.
     */
    @Test
    void publicLayoutAndValueModelsAcceptFormerFixedLimitsPlusOne() {
        LayoutType.IntegerType integer = new LayoutType.IntegerType(8, false);
        List<InitializedValue> elements =
                java.util.Collections.nCopies(
                        65, new InitializedValue.IntegerValue(UInt64.fromBits(1), 8, false));
        InitializedValue.ArrayValue array = new InitializedValue.ArrayValue(integer, elements);
        assertEquals(65, array.elements().size());
        assertEquals(65, new LayoutType.ArrayType(integer, 65).count());

        LayoutMember member = new LayoutMember("field", UInt64.fromBits(0), 0, integer);
        List<LayoutMember> members = java.util.Collections.nCopies(4097, member);
        List<MemberResult> values =
                java.util.Collections.nCopies(
                        4097,
                        new MemberResult(
                                member,
                                new MemberResult.Value(
                                        new InitializedValue.IntegerValue(
                                                UInt64.fromBits(1), 8, false))));
        LayoutType.StructType layout =
                new LayoutType.StructType("large", UInt64.fromBits(1_048_577), members);
        InitializedValue.StructValue value =
                new InitializedValue.StructValue("large", UInt64.fromBits(1_048_577), values);
        assertEquals(4097, layout.members().size());
        assertEquals(1_048_577L, layout.byteSize().toBits());
        assertEquals(4097, value.members().size());
        assertEquals(1_048_577L, value.byteSize().toBits());
    }

    /** Checks iterative equality and hashing for deep layout and initialized-value graphs. */
    @Test
    void deepLayoutAndInitializedValueGraphsCompareAndHashIteratively() {
        LayoutType layout = new LayoutType.IntegerType(8, false);
        InitializedValue value = new InitializedValue.IntegerValue(UInt64.fromBits(3), 8, false);
        for (int depth = 0; depth < 1_025; depth++) {
            LayoutMember member = new LayoutMember("field", UInt64.fromBits(0), 0, layout);
            layout = new LayoutType.StructType("node", UInt64.fromBits(1), List.of(member));
            value =
                    new InitializedValue.StructValue(
                            "node",
                            UInt64.fromBits(1),
                            List.of(new MemberResult(member, new MemberResult.Value(value))));
        }
        FactValue left =
                new FactValue.InitializedObjectValue(
                        "symbol",
                        "node",
                        UInt64.fromBits(16),
                        (InitializedValue.StructValue) value);

        LayoutType otherLayout = new LayoutType.IntegerType(8, false);
        InitializedValue otherValue =
                new InitializedValue.IntegerValue(UInt64.fromBits(3), 8, false);
        for (int depth = 0; depth < 1_025; depth++) {
            LayoutMember member = new LayoutMember("field", UInt64.fromBits(0), 0, otherLayout);
            otherLayout = new LayoutType.StructType("node", UInt64.fromBits(1), List.of(member));
            otherValue =
                    new InitializedValue.StructValue(
                            "node",
                            UInt64.fromBits(1),
                            List.of(new MemberResult(member, new MemberResult.Value(otherValue))));
        }
        FactValue right =
                new FactValue.InitializedObjectValue(
                        "symbol",
                        "node",
                        UInt64.fromBits(16),
                        (InitializedValue.StructValue) otherValue);

        assertNotSame(left, right);
        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
        assertTrue(new HashSet<>(List.of(left)).contains(right));
        assertNotSame(right, deepObject(4));
        assertNotEquals(right, deepObject(4));
        assertEquals(layout, otherLayout);
        assertEquals(layout.hashCode(), otherLayout.hashCode());
    }

    /**
     * Checks iterative equality and hashing for deep evidence, candidate, and fact-result graphs.
     */
    @Test
    void deepEvidenceCandidateAndFactResultGraphsCompareAndHashIteratively() {
        FactValue leftValue = deepObject(3);
        FactValue rightValue = deepObject(3);
        EvidenceLocation location =
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(0), UInt64.fromBits(1));
        SupportObservation leftSupport = deepSupport(location);
        SupportObservation rightSupport = deepSupport(location);
        CandidateEvidence leftEvidence =
                new CandidateEvidence(
                        FactKind.INITIALIZED_OBJECT,
                        method(FactKind.INITIALIZED_OBJECT),
                        SOURCE,
                        location,
                        List.of(leftSupport));
        CandidateEvidence rightEvidence =
                new CandidateEvidence(
                        FactKind.INITIALIZED_OBJECT,
                        method(FactKind.INITIALIZED_OBJECT),
                        SOURCE,
                        location,
                        List.of(rightSupport));
        ValueCandidate<FactValue> leftCandidate =
                new ValueCandidate<>(
                        leftValue, VerificationLevel.SINGLE_SOURCE, true, List.of(leftEvidence));
        ValueCandidate<FactValue> rightCandidate =
                new ValueCandidate<>(
                        rightValue, VerificationLevel.SINGLE_SOURCE, true, List.of(rightEvidence));
        FactResult<FactValue> leftResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(leftCandidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        QUERY,
                                        SOURCE,
                                        FactAttempt.State.CANDIDATE,
                                        new io.github.nickji2019.kernelsymbolextractor.api.id
                                                .StableCode("test.value"))),
                        List.of());
        FactResult<FactValue> rightResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(rightCandidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        QUERY,
                                        SOURCE,
                                        FactAttempt.State.CANDIDATE,
                                        new io.github.nickji2019.kernelsymbolextractor.api.id
                                                .StableCode("test.value"))),
                        List.of());

        assertEquals(leftEvidence, rightEvidence);
        assertEquals(leftEvidence.hashCode(), rightEvidence.hashCode());
        assertEquals(leftCandidate, rightCandidate);
        assertEquals(leftCandidate.hashCode(), rightCandidate.hashCode());
        assertEquals(leftResult, rightResult);
        assertEquals(leftResult.hashCode(), rightResult.hashCode());
    }
}
