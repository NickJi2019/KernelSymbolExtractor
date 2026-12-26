/*
 * Reports invalid model construction with a reason and the associated field name.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

/** Reports a local, format-independent object construction contract violation. */
public final class ModelConstructionException extends IllegalArgumentException {
    /** Violated model constraint. */
    private final Reason reason;

    /** Name of the model field that failed validation. */
    private final String fieldName;

    /**
     * Creates a construction exception identifying the invalid reason and field.
     *
     * @param reason reason code
     * @param fieldName field name
     */
    public ModelConstructionException(Reason reason, String fieldName) {
        super(message(reason, fieldName));
        this.reason = Objects.requireNonNull(reason, "reason");
        this.fieldName = Objects.requireNonNull(fieldName, "fieldName");
    }

    /** Builds the diagnostic message for a reason and field name. */
    private static String message(Reason reason, String fieldName) {
        return "Model construction failed: " + reason + " at " + fieldName;
    }

    /**
     * Returns the model-construction reason.
     *
     * @return stable reason code
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Returns the field name associated with the construction error.
     *
     * @return name of the model field
     */
    public String fieldName() {
        return fieldName;
    }

    /** The closed set of construction failures handled by public model constructors. */
    public enum Reason {
        /** A required model field was null. */
        NULL_FIELD,
        /** A collection contained a null element. */
        NULL_ELEMENT,
        /** A collection exceeded a hard size limit. */
        COLLECTION_HARD_LIMIT,
        /** A model field contained a value outside its allowed domain. */
        INVALID_VALUE,
        /** A collection or map contained a duplicate key where uniqueness is required. */
        DUPLICATE_KEY
    }
}
