package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/** Projects one named byte-offset binding to the caller-declared C member. */
public record MemberOffsetRule(MemberTarget target, RulePattern pattern, Optional<String> label,
                               OffsetVariable output) implements CodeRule {
    public MemberOffsetRule {
        ModelSupport.require(target, "target"); ModelSupport.require(label, "label");
        label.ifPresent(value -> ModelSupport.requireString(value, "label"));
        RulePattern.validate(pattern, output);
    }
}
