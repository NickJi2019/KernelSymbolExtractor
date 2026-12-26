package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/** Projects a relation to true, closed absence to false, and leaves unknown without a value. */
public record CodePredicateRule(PredicateTarget target, RulePattern pattern,
                                Optional<String> label) implements CodeRule {
    public CodePredicateRule {
        ModelSupport.require(target, "target");
        ModelSupport.require(label, "label");
        label.ifPresent(value -> ModelSupport.requireString(value, "label"));
        RulePattern.validate(pattern);
    }
}
