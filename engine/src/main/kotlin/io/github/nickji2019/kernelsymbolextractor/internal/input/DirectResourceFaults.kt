package io.github.nickji2019.kernelsymbolextractor.internal.input


/** Per-call allocation failure seam for direct resource contract tests. */
internal interface DirectResourceFaults {
    fun beforeStreamingParserInitialization() {}
    fun beforeResourceConstruction() {}
    fun beforeImmutableListConstruction() {}
    fun beforeFdtResourceConstruction(index: Int) {}
    fun beforeReadyOutcomeConstruction() {}

    companion object {
        val NONE: DirectResourceFaults = object : DirectResourceFaults {}
    }
}
