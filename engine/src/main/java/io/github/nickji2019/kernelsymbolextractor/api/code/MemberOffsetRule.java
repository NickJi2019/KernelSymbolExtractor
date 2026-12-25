package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/** Caller declaration associating a structural proof with a C member. */
public record MemberOffsetRule(MemberTarget target, OffsetPattern pattern, Optional<String> label) implements CodeRule {
    public MemberOffsetRule(MemberTarget target, OffsetPattern pattern) { this(target, pattern, Optional.empty()); }
    public MemberOffsetRule {
        ModelSupport.require(target, "target"); ModelSupport.require(pattern, "pattern"); ModelSupport.require(label, "label");
        label.ifPresent(value -> ModelSupport.requireString(value, "label"));
    }
}
