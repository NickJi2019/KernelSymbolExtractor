/*
 * Checks exact code-target matching for member and predicate queries.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.nickji2019.kernelsymbolextractor.api.code.MemberTarget;
import io.github.nickji2019.kernelsymbolextractor.api.code.PredicateTarget;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Exercises matching rules for code member and predicate targets. */
class CodeTargetMatchingTest {
    /** Checks full member identity matching regardless of provider selection. */
    @Test
    void matchesFullMemberIdentityIndependentlyOfProviderSelection() {
        var target = new MemberTarget("T", List.of("field"));
        var query = FactQuery.memberOffset("T", "field", ProviderKind.BTF);
        assertTrue(query.matchesCodeTarget(target));
        assertFalse(query.matchesCodeTarget(new MemberTarget("U", List.of("field"))));
        assertFalse(query.matchesCodeTarget(new MemberTarget("T", List.of("field", "nested"))));
        assertFalse(query.matchesCodeTarget(new PredicateTarget("field")));
        assertFalse(
                FactQuery.memberOffset(FactScope.kernelModule("m"), "T", "field")
                        .matchesCodeTarget(target));
        assertFalse(FactQuery.typeSize("T").matchesCodeTarget(target));
        assertFalse(query.matchesCodeTarget(null));
    }

    /** Verifies that a predicate requires kernel scope and exact key. */
    @Test
    void predicateRequiresKernelScopeAndExactKey() {
        var query = FactQuery.codePredicate("flag");
        var target = new PredicateTarget("flag");
        assertTrue(query.matchesCodeTarget(target));
        assertFalse(query.matchesCodeTarget(new PredicateTarget("other")));
        assertFalse(query.matchesCodeTarget(new MemberTarget("T", List.of("flag"))));
        assertFalse(
                FactQuery.codePredicate(FactScope.kernelModule("m"), "flag", query.verification())
                        .matchesCodeTarget(target));
    }
}
