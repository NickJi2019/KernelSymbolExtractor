/*
 * Defines the target projection produced by a code rule.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

/** Data describing a fact's target and its machine-code relation; never an executable callback. */
public sealed interface CodeRule permits MemberOffsetRule, CodePredicateRule {
    /**
     * Returns the output target of this code rule.
     *
     * @return target fact identified by the rule
     */
    CodeTarget target();

    /**
     * Returns the relation pattern evaluated by this code rule.
     *
     * @return code pattern used by the rule
     */
    RulePattern pattern();
}
