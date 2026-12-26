package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueConstraint;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

public record FactRequirement(String key, FactValueType valueType, boolean required, List<ProbeSpec> probes,
                              List<ValueConstraint> constraints, VerificationPolicy verification) {
    public FactRequirement(String key, FactValueType valueType, boolean required,
                           List<ProbeSpec> probes, List<ValueConstraint> constraints, VerificationPolicy verification) {
        this.key = ModelSupport.requireFactKey(key, "key");
        this.valueType = ModelSupport.require(valueType, "valueType");
        this.required = required;
        this.probes = ModelSupport.copyList(probes, "probes");
        this.constraints = ModelSupport.copyList(constraints, "constraints");
        this.verification = ModelSupport.require(verification, "verification");
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof FactRequirement that
                && required == that.required && key.equals(that.key) && valueType.equals(that.valueType)
                && probes.equals(that.probes) && constraints.equals(that.constraints)
                && verification.equals(that.verification);
    }
}
