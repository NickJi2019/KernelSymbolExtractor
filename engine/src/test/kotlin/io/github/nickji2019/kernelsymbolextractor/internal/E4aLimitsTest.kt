/*
 * Tests the E4A merge behavior against parser budget limits.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks the merge removes report counters without changing parser budgets. */
internal class E4aLimitsTest {
    /** Verifies report-counter removal leaves parser budgets unchanged. */
    @Test
    fun mergeRemovesReportCountersWithoutChangingParserBudgets() {
        assertEquals(1_024, StandardLimits.btf.maxFacts())
        assertEquals(64, StandardLimits.btf.maxProbesPerFact())
        assertEquals(32, StandardLimits.btf.maxRootArtifacts())
        assertEquals(256, StandardLimits.btf.maxCandidatesPerFact())
        assertEquals(65_536, StandardLimits.btf.maxProviderObservations())
        assertEquals(4, StandardLimits.btf.maxProviders())
        assertEquals(4_096, StandardLimits.btf.maxDiagnostics())
        assertEquals(256, StandardLimits.btf.maxEvidenceDependencies())
        assertEquals(4_096, StandardLimits.btf.maxExpressionNodes())
        assertEquals(64, StandardLimits.btf.maxExpressionDepth())
        assertEquals(64, StandardLimits.btf.maxBtfNestingDepth())

        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxFacts())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxProbesPerFact())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxRootArtifacts())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxCandidatesPerFact())
        assertEquals(Long.MAX_VALUE, StandardLimits.merge.maxProviderObservations())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxProviders())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxDiagnostics())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxEvidenceDependencies())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxExpressionNodes())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxExpressionDepth())
        assertEquals(Int.MAX_VALUE, StandardLimits.merge.maxBtfNestingDepth())
        assertTrue(StandardLimits.btf.maxArtifactBytes() == StandardLimits.merge.maxArtifactBytes())
        assertTrue(
            StandardLimits.btf.maxDecompressedBytes() ==
                StandardLimits.merge.maxDecompressedBytes())
    }
}
