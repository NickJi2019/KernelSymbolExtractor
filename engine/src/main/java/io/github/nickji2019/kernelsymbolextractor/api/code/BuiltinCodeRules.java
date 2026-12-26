package io.github.nickji2019.kernelsymbolextractor.api.code;

import java.util.List;

/** Internal owner of the built-in catalog; no rules are currently included. */
final class BuiltinCodeRules {
    private BuiltinCodeRules() {}

    static CodeRuleSet create() {
        return new CodeRuleSet(List.of());
    }
}
