/*
 * Defines the requested fact key, value type, probes, constraints and verification policy.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueConstraint;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Describes one fact requirement and its probe and value constraints.
 *
 * @param key fact key
 * @param valueType required fact value type
 * @param required whether the fact is required
 * @param probes probe specifications for the fact
 * @param constraints value constraints for the fact
 * @param verification verification policy for the fact
 */
public record FactRequirement(
        String key,
        FactValueType valueType,
        boolean required,
        List<ProbeSpec> probes,
        List<ValueConstraint> constraints,
        VerificationPolicy verification) {
    /**
     * Validates and stores a fact requirement with an immutable probe and constraint list.
     *
     * @param key fact key
     * @param valueType required fact value type
     * @param required whether the fact is required
     * @param probes probe specifications for the fact
     * @param constraints value constraints for the fact
     * @param verification verification policy for the fact
     */
    public FactRequirement(
            String key,
            FactValueType valueType,
            boolean required,
            List<ProbeSpec> probes,
            List<ValueConstraint> constraints,
            VerificationPolicy verification) {
        this.key = ModelSupport.requireFactKey(key, "key");
        this.valueType = ModelSupport.require(valueType, "valueType");
        this.required = required;
        this.probes = ModelSupport.copyList(probes, "probes");
        this.constraints = ModelSupport.copyList(constraints, "constraints");
        this.verification = ModelSupport.require(verification, "verification");
    }

    /**
     * Compares fact requirements by all declared requirement fields.
     *
     * @param other object to compare with this fact requirement
     * @return lookup result for the requested member offset
     */
    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof FactRequirement that
                        && required == that.required
                        && key.equals(that.key)
                        && valueType.equals(that.valueType)
                        && probes.equals(that.probes)
                        && constraints.equals(that.constraints)
                        && verification.equals(that.verification);
    }
}
