/*
 * Defines a code rule that projects a matched relation to a member offset.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/**
 * Projects one named byte-offset binding to the caller-declared C member.
 *
 * @param target rule target
 * @param pattern rule pattern
 * @param label optional label
 * @param output output variable
 */
public record MemberOffsetRule(
        MemberTarget target, RulePattern pattern, Optional<String> label, OffsetVariable output)
        implements CodeRule {
    /** Requires a valid type, nonempty member path, output variable, and pattern. */
    public MemberOffsetRule {
        ModelSupport.require(target, "target");
        ModelSupport.require(label, "label");
        label.ifPresent(value -> ModelSupport.requireString(value, "label"));
        RulePattern.validate(pattern, output);
    }
}
