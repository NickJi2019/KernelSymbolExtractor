/*
 * Models the possible outcomes of resolving a fact query.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** The decision for one caller fact after all submitted observations are considered. */
public sealed interface FactResolution
        permits FactResolution.Value,
                FactResolution.Missing,
                FactResolution.Conflict,
                FactResolution.Invalid {
    /**
     * Carries a resolved value, its evidence level, and whether it meets the query policy.
     *
     * @param value represented value
     * @param level verification level
     * @param policySatisfied whether the policy is satisfied
     */
    record Value(FactValue value, VerificationLevel level, boolean policySatisfied)
            implements FactResolution {
        /** Validates the resolved value and verification metadata. */
        public Value {
            ModelSupport.require(value, "value");
            ModelSupport.require(level, "level");
        }
    }

    /** Represents a query for which no value was found. */
    record Missing() implements FactResolution {}

    /**
     * Represents a query with multiple conflicting values.
     *
     * @param values represented values
     */
    record Conflict(List<FactValue> values) implements FactResolution {
        /** Copies the values associated with a conflict. */
        public Conflict {
            values = ModelSupport.copyList(values, "values");
        }
    }

    /**
     * Represents a query rejected because its inputs or evidence were invalid.
     *
     * @param reasons invalidity reasons
     */
    record Invalid(List<StableCode> reasons) implements FactResolution {
        /** Copies the stable reason codes for an invalid resolution. */
        public Invalid {
            reasons = ModelSupport.copyList(reasons, "reasons");
        }
    }
}
