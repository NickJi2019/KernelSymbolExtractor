/*
 * Checks stack-safe dependency-link equality and support-graph comparison semantics.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises iterative equality and hashing for dependency-link graphs. */
final class DependencyLinkScaleTest {
    private static final EvidenceLocation LOCATION =
            new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4));
    private static final VerificationPolicy POLICY =
            new VerificationPolicy.RequireIndependentFamilies(1);
    private static final SourceAttempt SOURCE = source();

    /** Creates a typed enum query for the requested type and member names. */
    private static FactQuery.EnumValue query(String typeName, String memberName) {
        return FactQuery.enumValue(typeName, memberName, POLICY);
    }

    /** Creates the evidence method used by dependency-link fixtures. */
    private static EvidenceMethod method() {
        return new EvidenceMethod(
                ProviderKind.BTF,
                EvidenceFamily.TYPE_INFO,
                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.enum_value"),
                java.util.Set.of(FactKind.ENUM_VALUE));
    }

    /** Builds a nested dependency-link chain of the requested depth. */
    private static DependencyLink chain(int depth) {
        DependencyLink previous = null;
        for (int index = 0; index < depth; index++) {
            FactQuery.EnumValue query = query("enumx", "value");
            FactValue.SignedValue value = new FactValue.SignedValue(index);
            SupportObservation support =
                    new SupportObservation(
                            query,
                            value,
                            method(),
                            LOCATION,
                            SOURCE,
                            List.of(),
                            Optional.ofNullable(previous));
            CandidateEvidence evidence =
                    new CandidateEvidence(
                            FactKind.ENUM_VALUE, method(), SOURCE, LOCATION, List.of(support));
            ValueCandidate<FactValue.SignedValue> candidate =
                    new ValueCandidate<>(
                            value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
            previous = new DependencyLink(query, candidate);
        }
        return previous;
    }

    /** Creates the source attempt referenced by dependency-link fixtures. */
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

    /** Verifies that deep dependency links use iterative value equality and hashing. */
    @Test
    void deepDependencyLinksUseIterativeValueEqualityAndHashing() {
        DependencyLink left = chain(1_025);
        DependencyLink right = chain(1_025);

        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
        assertTrue(new HashSet<>(List.of(left)).contains(right));
        assertNotEquals(left, null);
        assertNotEquals(left, chain(1_024));
    }

    /** Checks that support equality distinguishes an empty support list from a dependency link. */
    @Test
    void supportEqualityDistinguishesEmptySupportAndDependencyLink() {
        FactQuery.EnumValue query = query("enumx", "value");
        FactValue.SignedValue value = new FactValue.SignedValue(7);
        SupportObservation leaf =
                new SupportObservation(query, value, method(), LOCATION, SOURCE, List.of());
        SupportObservation empty =
                new SupportObservation(
                        query, value, method(), LOCATION, SOURCE, List.of(), Optional.empty());
        SupportObservation withChild =
                new SupportObservation(
                        query, value, method(), LOCATION, SOURCE, List.of(leaf), Optional.empty());
        DependencyLink link = chain(1);
        SupportObservation withLink =
                new SupportObservation(
                        query, value, method(), LOCATION, SOURCE, List.of(), Optional.of(link));

        assertEquals(
                empty,
                new SupportObservation(
                        query, value, method(), LOCATION, SOURCE, List.of(), Optional.empty()));
        assertNotEquals(empty, withChild);
        assertNotEquals(empty, withLink);
    }

    /**
     * Checks support graph list equality using list semantics across collection implementations.
     */
    @Test
    void supportGraphListComparisonUsesListSemanticsAcrossImplementations() {
        SupportObservation support =
                new SupportObservation(
                        query("enumx", "value"),
                        new FactValue.SignedValue(7),
                        method(),
                        LOCATION,
                        SOURCE,
                        List.of());
        List<SupportObservation> mutable = new ArrayList<>(List.of(support));
        List<SupportObservation> immutable = List.of(support);

        assertTrue(SupportStructure.graphEquals(mutable, immutable));
        assertFalse(SupportStructure.graphEquals(null, immutable));
        assertFalse(SupportStructure.graphEquals(mutable, List.of()));
    }
}
