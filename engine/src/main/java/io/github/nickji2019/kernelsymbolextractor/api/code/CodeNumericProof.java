package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** Independent numeric proof conditions for one candidate, including named load-to-use roles. */
public record CodeNumericProof(boolean taskBaseProven, boolean displacementConsistent,
        boolean rangeComplete, boolean cfgComplete, List<String> corroboratingSites,
        ProofScope scope) {
    public enum ProofScope { BOUNDED_FUNCTION, TARGET_CALL_PREFIX }

    public CodeNumericProof(boolean taskBaseProven, boolean displacementConsistent,
            boolean rangeComplete, boolean cfgComplete, List<String> corroboratingSites) {
        this(taskBaseProven, displacementConsistent, rangeComplete, cfgComplete,
                corroboratingSites, ProofScope.BOUNDED_FUNCTION);
    }

    public CodeNumericProof {
        corroboratingSites = ModelSupport.copyList(corroboratingSites, "corroboratingSites");
        ModelSupport.require(scope, "scope");
        for (String site : corroboratingSites) ModelSupport.requireSymbolText(site, "corroboratingSite");
    }
}
