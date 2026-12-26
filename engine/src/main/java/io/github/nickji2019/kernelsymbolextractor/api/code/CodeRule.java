package io.github.nickji2019.kernelsymbolextractor.api.code;

/** Data describing a fact's target and its machine-code relation; never an executable callback. */
public sealed interface CodeRule permits MemberOffsetRule, CodePredicateRule {
    CodeTarget target();
    RulePattern pattern();
}
