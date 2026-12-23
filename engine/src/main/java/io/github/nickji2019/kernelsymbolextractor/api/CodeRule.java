package io.github.nickji2019.kernelsymbolextractor.api;

/** Immutable code proof description, either a specialized builtin or caller structural rule. */
public sealed interface CodeRule permits MemberOffsetRule, BuiltinCodeRule {
    MemberTarget target();
}
