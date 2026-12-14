package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Independent numeric proof conditions for one candidate. */
public record CodeNumericProof(boolean taskBaseProven, boolean displacementConsistent,
        boolean rangeComplete, boolean cfgComplete, List<String> corroboratingSites) {
    public CodeNumericProof {
        corroboratingSites = ModelSupport.copyList(corroboratingSites, "corroboratingSites");
        for (String site : corroboratingSites) ModelSupport.requireSymbolText(site, "corroboratingSite");
    }
}
