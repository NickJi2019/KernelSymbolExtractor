package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

/**
 * Reports a local, format-independent object construction contract violation.
 */
public final class ModelConstructionException extends IllegalArgumentException {
    private final Reason reason;
    private final String fieldName;
    public ModelConstructionException(Reason reason, String fieldName) {
        super(message(reason, fieldName));
        this.reason = Objects.requireNonNull(reason, "reason");
        this.fieldName = Objects.requireNonNull(fieldName, "fieldName");
    }

    private static String message(Reason reason, String fieldName) {
        return "Model construction failed: " + reason + " at " + fieldName;
    }

    public Reason reason() {
        return reason;
    }

    public String fieldName() {
        return fieldName;
    }

    /**
     * The closed set of construction failures handled by public model constructors.
     */
    public enum Reason {
        NULL_FIELD,
        NULL_ELEMENT,
        COLLECTION_HARD_LIMIT,
        INVALID_VALUE,
        DUPLICATE_KEY
    }
}
