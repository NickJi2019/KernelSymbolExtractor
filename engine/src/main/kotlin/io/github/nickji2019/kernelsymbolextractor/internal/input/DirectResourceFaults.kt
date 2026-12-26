/*
 * Defines fault-injection hooks for direct-resource preparation failure paths.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input

/** Per-call allocation failure seam for direct resource contract tests. */
internal interface DirectResourceFaults {
    /** Runs the fault hook before initializing the streaming parser. */
    fun beforeStreamingParserInitialization() {}

    /** Runs the fault hook before constructing a prepared resource. */
    fun beforeResourceConstruction() {}

    /** Runs the fault hook before making a prepared resource list immutable. */
    fun beforeImmutableListConstruction() {}

    /** Runs the fault hook before constructing the indexed FDT resource. */
    fun beforeFdtResourceConstruction(index: Int) {}

    /** Runs the fault hook before constructing a successful preparation outcome. */
    fun beforeReadyOutcomeConstruction() {}

    companion object {
        val NONE: DirectResourceFaults = object : DirectResourceFaults {}
    }
}
