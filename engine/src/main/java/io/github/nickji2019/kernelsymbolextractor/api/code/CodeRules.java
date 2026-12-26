/*
 * Provides factory methods for code predicate and member-offset rules.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Optional;

/** Factories for caller-supplied immutable code rules. */
public final class CodeRules {
    /** Prevents construction of this static rule factory class. */
    private CodeRules() {}

    /**
     * Returns the built-in rule set, which is currently empty.
     * Platform-specific experimental rules are provided separately in samples.
     *
     * @return immutable built-in rules
     */
    public static CodeRuleSet builtin() {
        return BuiltinCodeRules.create();
    }

    /**
     * Creates a code predicate rule keyed by the supplied stable identifier.
     *
     * @param key fact or predicate key
     * @param pattern rule pattern
     * @return code predicate rule for the supplied key and pattern
     */
    public static CodePredicateRule codePredicate(String key, RulePattern pattern) {
        return new CodePredicateRule(new PredicateTarget(key), pattern, Optional.empty());
    }

    /**
     * Creates a member-offset rule for one member and its output variable.
     *
     * @param type structure type
     * @param member structure member
     * @param output output variable
     * @param pattern rule pattern
     * @return member offset rule
     */
    public static MemberOffsetRule memberOffset(
            String type, String member, OffsetVariable output, RulePattern pattern) {
        return memberOffset(type, List.of(ModelSupport.require(member, "member")), output, pattern);
    }

    /**
     * Creates a member-offset rule for a nested member path and output variable.
     *
     * @param type structure type
     * @param path member path
     * @param output output variable
     * @param pattern rule pattern
     * @return member offset rule
     */
    public static MemberOffsetRule memberOffset(
            String type, List<String> path, OffsetVariable output, RulePattern pattern) {
        return new MemberOffsetRule(
                new MemberTarget(type, path), pattern, Optional.empty(), output);
    }
}
