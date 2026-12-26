/*
 * Groups validated code rules for one analysis request.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * An immutable ordered rule snapshot, with structurally equal descriptions deduplicated.
 *
 * @param rules rule list
 */
public record CodeRuleSet(List<CodeRule> rules) {
    /** Requires an immutable list of valid rules with no duplicate targets. */
    public CodeRuleSet {
        rules = List.copyOf(new LinkedHashSet<>(ModelSupport.copyList(rules, "rules")));
    }
}
