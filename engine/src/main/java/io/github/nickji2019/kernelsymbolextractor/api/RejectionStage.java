/*
 * Defines stages at which a request or input may be rejected before extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the validation or acquisition stage that rejected an operation. */
public enum RejectionStage {
    /** The request or its parameters failed validation before input acquisition. */
    REQUEST_VALIDATION,
    /** The requested input could not be acquired for extraction. */
    INPUT_ACQUISITION
}
