package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberOffsetRule;

/**
 * Internal shared verification accounting: rule labels do not make reused physical proof independent.
 *
 * @hidden
 */
public final class EvidenceIndependence {
    private EvidenceIndependence() {
    }

    public static VerificationLevel level(List<? extends FactEvidence> evidence) {
        long families = evidence.stream().map(FactEvidence::family).distinct().count();
        return families > 1 ? VerificationLevel.CROSS_METHOD
                : groups(evidence) > 1 ? VerificationLevel.SAME_METHOD : VerificationLevel.SINGLE_SOURCE;
    }

    public static boolean satisfies(FactQuery<?> query, List<? extends FactEvidence> evidence) {
        VerificationPolicy policy = QuerySemantics.verification(query);
        if (policy == null) return !evidence.isEmpty();
        if (policy instanceof VerificationPolicy.RequireIndependentFamilies required)
            return evidence.stream().map(FactEvidence::family).distinct().count() >= required.minimum();
        VerificationPolicy.AllowIndependentRecipes required = (VerificationPolicy.AllowIndependentRecipes) policy;
        if (required.family() == EvidenceFamily.DERIVED) return false;
        ArrayList<FactEvidence> selected = new ArrayList<>();
        for (FactEvidence item : evidence) if (item.family() == required.family()) selected.add(item);
        return groups(selected) >= required.minimum();
    }

    private static int groups(List<? extends FactEvidence> evidence) {
        int[] parent = new int[evidence.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (int i = 0; i < parent.length; i++)
            for (int j = 0; j < i; j++) {
                FactEvidence a = evidence.get(i), b = evidence.get(j);
                if (a.family() == b.family() && (a.family()==EvidenceFamily.CODE_ANALYSIS
                        ? !separateCode(a,b) : a.method().recipeCode().equals(b.method().recipeCode())))
                    parent[root(parent, i)] = root(parent, j);
            }
        int count = 0;
        for (int i = 0; i < parent.length; i++) if (root(parent, i) == i) count++;
        return count;
    }

    private static int root(int[] parent, int index) {
        while (parent[index] != index) {
            parent[index] = parent[parent[index]];
            index = parent[index];
        }
        return index;
    }

    private static boolean separateCode(FactEvidence a, FactEvidence b) {
        if(!(a instanceof CandidateEvidence ca) || !(b instanceof CandidateEvidence cb)
                || ca.codeRule().isEmpty() || cb.codeRule().isEmpty()) return false;
        var ma=ca.codeRule().get().mapping();var mb=cb.codeRule().get().mapping();
        if(ma.isEmpty() || mb.isEmpty() || ma.get().resourceOrigin().root()!=mb.get().resourceOrigin().root()
                || !ma.equals(mb)) return false;
        Set<Long> left=codeSites(ca);Set<Long> right=codeSites(cb);
        if(left.isEmpty() || right.isEmpty()) return false;
        return left.stream().noneMatch(right::contains);
    }
    private static Set<Long> codeSites(CandidateEvidence evidence) {
        Set<Long> result=new HashSet<>();
        var observation=evidence.codeRule().orElseThrow();
        var output=((MemberOffsetRule)observation.rule()).output();
        for(int index:evidence.codeSelection().orElseThrow().witnessIndexes())
            for(var pc:observation.semanticProof().orElseThrow().witnesses().get(index).offsetBindingSites().get(output))
                for(var word:observation.instructions()) if(word.textRelativePc().equals(pc)) result.add(word.imageOffset().toBits());
        return result;
    }
}
