package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueConstraint;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Objects;

public final class FactRequirement {
    private final String key;
    private final FactValueType valueType;
    private final boolean required;
    private final List<ProbeSpec> probes;
    private final List<ValueConstraint> constraints;
    private final VerificationPolicy verification;

    public FactRequirement(String key, FactValueType valueType, boolean required,
            List<ProbeSpec> probes, List<ValueConstraint> constraints, VerificationPolicy verification) {
        this.key = ModelSupport.requireFactKey(key, "key");
        this.valueType = ModelSupport.require(valueType, "valueType");
        this.required = required;
        this.probes = ModelSupport.copyList(probes, "probes");
        this.constraints = ModelSupport.copyList(constraints, "constraints");
        this.verification = ModelSupport.require(verification, "verification");
    }

    public String key() { return key; }
    public FactValueType valueType() { return valueType; }
    public boolean required() { return required; }
    public List<ProbeSpec> probes() { return probes; }
    public List<ValueConstraint> constraints() { return constraints; }
    public VerificationPolicy verification() { return verification; }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof FactRequirement that
                && required == that.required && key.equals(that.key) && valueType.equals(that.valueType)
                && probes.equals(that.probes) && constraints.equals(that.constraints)
                && verification.equals(that.verification);
    }
    @Override public int hashCode() {
        return Objects.hash(key, valueType, required, probes, constraints, verification);
    }
}
