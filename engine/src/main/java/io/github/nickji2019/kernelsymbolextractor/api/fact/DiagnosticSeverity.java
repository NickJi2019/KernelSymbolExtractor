/*
 * Defines severity levels for extraction diagnostics.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Identifies the severity assigned to a diagnostic. */
public enum DiagnosticSeverity {
    /** The diagnostic is informational and does not itself indicate a problem. */
    INFO,
    /** The diagnostic warns of a condition that may affect interpretation. */
    WARNING,
    /** The diagnostic reports an error condition. */
    ERROR
}
