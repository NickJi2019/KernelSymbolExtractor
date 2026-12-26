/*
 * Signals that the loaded SLEIGH language definition has an unexpected identity.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support;

/** Fixed language artifact identity was not satisfied. */
public final class LanguageIdentityException extends java.io.IOException {
    /** Creates the language identity failure with its diagnostic message. */
    public LanguageIdentityException() {
        super("SLA identity mismatch");
    }
}
