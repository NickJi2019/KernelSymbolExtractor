package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.LinkedHashSet;
import java.util.List;

/** An immutable ordered rule snapshot, with structurally equal descriptions deduplicated. */
public record CodeRuleSet(List<CodeRule> rules) {
    public CodeRuleSet { rules = List.copyOf(new LinkedHashSet<>(ModelSupport.copyList(rules, "rules"))); }
}
