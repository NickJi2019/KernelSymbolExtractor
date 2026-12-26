/*
 * Identifies the member path targeted by a code rule.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** C member identity declared by the rule author, independent of execution/provider choice. */
public record MemberTarget(String typeName, List<String> memberPath) implements CodeTarget {
    /** Requires a valid type name and nonempty member path. */
    public MemberTarget {
        ModelSupport.requireString(typeName, "typeName");
        memberPath = ModelSupport.copyList(memberPath, "memberPath");
        if (memberPath.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
        memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
    }

    public boolean matches(FactQuery<?> query) {
        return query instanceof FactQuery.MemberOffset member
                && member.typeName().equals(typeName)
                && member.memberPath().equals(memberPath)
                && member.scope().equals(FactScope.kernelImage());
    }
}
