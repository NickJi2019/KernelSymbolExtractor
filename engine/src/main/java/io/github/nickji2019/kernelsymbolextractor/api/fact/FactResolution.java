package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * The decision for one caller fact after all submitted observations are considered.
 */
public sealed interface FactResolution permits FactResolution.Value, FactResolution.Missing,
        FactResolution.Conflict, FactResolution.Invalid {
    record Value(FactValue value, VerificationLevel level, boolean policySatisfied) implements FactResolution {
        public Value {
            ModelSupport.require(value, "value");
            ModelSupport.require(level, "level");
        }
    }

    record Missing() implements FactResolution {
    }

    record Conflict(List<FactValue> values) implements FactResolution {
        public Conflict {
            values = ModelSupport.copyList(values, "values");
        }
    }

    record Invalid(List<StableCode> reasons) implements FactResolution {
        public Invalid {
            reasons = ModelSupport.copyList(reasons, "reasons");
        }
    }
}
