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
    fun maxFacts(): Int = maxFactsValue
    fun maxProbesPerFact(): Int = maxProbesPerFactValue
    fun maxRootArtifacts(): Int = maxRootArtifactsValue
    fun maxArtifactBytes(): UInt64 = maxArtifactBytesValue
    fun maxTotalArtifactBytes(): UInt64 = maxTotalArtifactBytesValue
    fun maxArchiveEntries(): Int = maxArchiveEntriesValue
    fun maxArchiveEntryBytes(): UInt64 = maxArchiveEntryBytesValue
    fun maxDecompressedBytes(): UInt64 = maxDecompressedBytesValue
    fun maxBtfTypes(): Int = maxBtfTypesValue
    fun maxBtfNestingDepth(): Int = maxBtfNestingDepthValue
    fun maxBtfStringBytes(): UInt64 = maxBtfStringBytesValue
    fun maxKallsymsLines(): Int = maxKallsymsLinesValue
    fun maxKallsymsLineBytes(): UInt64 = maxKallsymsLineBytesValue
    fun maxDisassemblyScanBytes(): UInt64 = maxDisassemblyScanBytesValue
    fun maxDisassemblyMatches(): Int = maxDisassemblyMatchesValue
    fun maxExpressionNodes(): Int = maxExpressionNodesValue
    fun maxExpressionDepth(): Int = maxExpressionDepthValue
    fun maxEvidenceDependencies(): Int = maxEvidenceDependenciesValue
    fun maxCandidatesPerFact(): Int = maxCandidatesPerFactValue
    fun maxProviderObservations(): Long = maxProviderObservationsValue
    fun maxProviders(): Int = maxProvidersValue
    fun maxDiagnostics(): Int = maxDiagnosticsValue
    fun maxVerificationIssues(): Int = maxVerificationIssuesValue
    fun maxTemporaryBytes(): UInt64 = maxTemporaryBytesValue
}
