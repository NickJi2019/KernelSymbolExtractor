/*
 * Defines the supported kernel distribution families used in build identity and source selection.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the distribution family associated with an extractor build or kernel input. */
public enum DistributionKind {
    /** The build identifies a released distribution artifact. */
    RELEASE,
    /** The build identifies a local distribution artifact. */
    LOCAL
}
