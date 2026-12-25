package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAddressMapping;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import java.util.*;

/**
 * Internal shared verification accounting: rule labels do not make reused physical proof independent.
 * @hidden
 */
public final class EvidenceIndependence {
    private EvidenceIndependence() {}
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
        for (int i = 0; i < parent.length; i++) for (int j = 0; j < i; j++) {
            FactEvidence a = evidence.get(i), b = evidence.get(j);
            if (a.family() == b.family() && (a.method().recipeCode().equals(b.method().recipeCode())
                    || reusedCodeProof(a, b))) parent[root(parent, i)] = root(parent, j);
        }
        int count = 0;
        for (int i = 0; i < parent.length; i++) if (root(parent, i) == i) count++;
        return count;
    }
    private static int root(int[] parent, int index) {
        while (parent[index] != index) { parent[index] = parent[parent[index]]; index = parent[index]; }
        return index;
    }
    private static boolean reusedCodeProof(FactEvidence first, FactEvidence second) {
        if (!(first instanceof CandidateEvidence a) || !(second instanceof CandidateEvidence b)
                || a.codeRule().isEmpty() || b.codeRule().isEmpty()) return false;
        CodeRuleObservation x = a.codeRule().get(), y = b.codeRule().get();
        if (x.mapping().isEmpty() || y.mapping().isEmpty()
                || x.instructions().isEmpty() || y.instructions().isEmpty()) return false;
        CodeAddressMapping xm = x.mapping().get(), ym = y.mapping().get();
        // Root identity and the actual resource mapping preserve caller provenance without hashes.
        if (xm.resourceOrigin().root() != ym.resourceOrigin().root() || !xm.equals(ym)) return false;
        return x.instructions().containsAll(y.instructions()) || y.instructions().containsAll(x.instructions());
    }
}
