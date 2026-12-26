/*
 * Names the terminal outcomes of provider execution.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Enumerates not-applicable, completed, and failed provider outcomes. */
public enum ProviderTerminalState {
    /** The provider did not apply to the request. */
    NOT_APPLICABLE,
    /** The provider completed its attempt. */
    COMPLETED,
    /** The provider attempt failed. */
    FAILED
}
