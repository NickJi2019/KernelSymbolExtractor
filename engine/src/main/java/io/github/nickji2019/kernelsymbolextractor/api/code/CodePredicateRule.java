/*
 * Defines a code predicate rule that evaluates a declared pattern against mapped code.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/**
 * Projects a relation to true, closed absence to false, and leaves unknown without a value.
 *
 * @param target rule target
 * @param pattern rule pattern
 * @param label optional label
 */
public record CodePredicateRule(PredicateTarget target, RulePattern pattern, Optional<String> label)
        implements CodeRule {
    /** Requires a valid nonblank key and a valid pattern. */
    public CodePredicateRule {
        ModelSupport.require(target, "target");
        ModelSupport.require(label, "label");
        label.ifPresent(value -> ModelSupport.requireString(value, "label"));
        RulePattern.validate(pattern);
    }
}
