/*
 * Defines the configurable resource and analysis ceilings that constrain work across engine
 * operations.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.api.UInt64

/** Version-owned bounds for one operation. */
internal data class ExtractionLimits(
    private val maxFactsValue: Int,
    private val maxProbesPerFactValue: Int,
    private val maxRootArtifactsValue: Int,
    private val maxArtifactBytesValue: UInt64,
    private val maxTotalArtifactBytesValue: UInt64,
    private val maxArchiveEntriesValue: Int,
    private val maxArchiveEntryBytesValue: UInt64,
    private val maxDecompressedBytesValue: UInt64,
    private val maxBtfTypesValue: Int,
    private val maxBtfNestingDepthValue: Int,
    private val maxBtfStringBytesValue: UInt64,
    private val maxKallsymsLinesValue: Int,
    private val maxKallsymsLineBytesValue: UInt64,
    private val maxDisassemblyScanBytesValue: UInt64,
    private val maxDisassemblyMatchesValue: Int,
    private val maxExpressionNodesValue: Int,
    private val maxExpressionDepthValue: Int,
    private val maxEvidenceDependenciesValue: Int,
    private val maxCandidatesPerFactValue: Int,
    private val maxProviderObservationsValue: Long,
    private val maxProvidersValue: Int,
    private val maxDiagnosticsValue: Int,
    private val maxVerificationIssuesValue: Int,
    private val maxTemporaryBytesValue: UInt64
) {
    /** Returns the maximum number of facts accepted in one operation. */
    fun maxFacts(): Int = maxFactsValue

    /** Returns the maximum provider probes allowed per fact. */
    fun maxProbesPerFact(): Int = maxProbesPerFactValue

    /** Returns the maximum number of root artifacts accepted for preparation. */
    fun maxRootArtifacts(): Int = maxRootArtifactsValue

    /** Returns the maximum byte length of one artifact. */
    fun maxArtifactBytes(): UInt64 = maxArtifactBytesValue

    /** Returns the maximum combined byte length of artifacts in an operation. */
    fun maxTotalArtifactBytes(): UInt64 = maxTotalArtifactBytesValue

    /** Returns the maximum number of archive entries examined. */
    fun maxArchiveEntries(): Int = maxArchiveEntriesValue

    /** Returns the maximum uncompressed size accepted for one archive entry. */
    fun maxArchiveEntryBytes(): UInt64 = maxArchiveEntryBytesValue

    /** Returns the maximum aggregate decompressed byte count. */
    fun maxDecompressedBytes(): UInt64 = maxDecompressedBytesValue

    /** Returns the maximum number of BTF types accepted by the parser. */
    fun maxBtfTypes(): Int = maxBtfTypesValue

    /** Returns the maximum nesting depth accepted while traversing BTF types. */
    fun maxBtfNestingDepth(): Int = maxBtfNestingDepthValue

    /** Returns the maximum total size of BTF strings accepted. */
    fun maxBtfStringBytes(): UInt64 = maxBtfStringBytesValue

    /** Returns the maximum number of kallsyms lines scanned. */
    fun maxKallsymsLines(): Int = maxKallsymsLinesValue

    /** Returns the maximum byte length of one kallsyms line. */
    fun maxKallsymsLineBytes(): UInt64 = maxKallsymsLineBytesValue

    /** Returns the maximum number of bytes scanned during disassembly. */
    fun maxDisassemblyScanBytes(): UInt64 = maxDisassemblyScanBytesValue

    /** Returns the maximum number of disassembly matches retained. */
    fun maxDisassemblyMatches(): Int = maxDisassemblyMatchesValue

    /** Returns the maximum number of nodes in an expression. */
    fun maxExpressionNodes(): Int = maxExpressionNodesValue

    /** Returns the maximum nesting depth of an expression. */
    fun maxExpressionDepth(): Int = maxExpressionDepthValue

    /** Returns the maximum number of evidence dependencies traversed. */
    fun maxEvidenceDependencies(): Int = maxEvidenceDependenciesValue

    /** Returns the maximum number of candidates retained for one fact. */
    fun maxCandidatesPerFact(): Int = maxCandidatesPerFactValue

    /** Returns the maximum number of provider observations accepted. */
    fun maxProviderObservations(): Long = maxProviderObservationsValue

    /** Returns the maximum number of providers planned for an operation. */
    fun maxProviders(): Int = maxProvidersValue

    /** Returns the maximum number of diagnostics retained. */
    fun maxDiagnostics(): Int = maxDiagnosticsValue

    /** Returns the maximum number of verification issues retained. */
    fun maxVerificationIssues(): Int = maxVerificationIssuesValue

    /** Returns the maximum temporary storage size used for prepared artifacts. */
    fun maxTemporaryBytes(): UInt64 = maxTemporaryBytesValue
}
