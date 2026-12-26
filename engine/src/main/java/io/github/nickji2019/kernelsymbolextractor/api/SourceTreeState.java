/*
 * Defines whether the producer source tree is clean, modified, or otherwise identified.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the recorded state of the source tree used to build the extractor. */
public enum SourceTreeState {
    /** The source tree was clean when the extractor was built. */
    CLEAN,
    /** The source tree contained local modifications when the extractor was built. */
    DIRTY,
    /** The source-tree state could not be determined. */
    UNKNOWN
}
