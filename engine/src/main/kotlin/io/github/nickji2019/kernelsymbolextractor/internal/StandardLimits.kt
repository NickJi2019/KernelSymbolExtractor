/*
 * Provides named limit profiles that balance input size and parsing cost for different engine
 * workflows.
 */

package io.github.nickji2019.kernelsymbolextractor.internal

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.internal.ReportContractLimits as Contract

/** Version-owned parser budgets; no caller configuration or timer. */
internal object StandardLimits {
    val btf =
        ExtractionLimits(
            Contract.FACTS,
            Contract.PROBES_PER_FACT,
            Contract.ROOT_ARTIFACTS,
            UInt64.fromBits(536_870_912L),
            UInt64.fromBits(1_073_741_824L),
            65_536,
            UInt64.fromBits(268_435_456L),
            UInt64.fromBits(536_870_912L),
            1_000_000,
            Contract.BTF_NESTING_DEPTH,
            UInt64.fromBits(134_217_728L),
            10_000_000,
            UInt64.fromBits(65_536L),
            UInt64.fromBits(134_217_728L),
            16_384,
            Contract.EXPRESSION_NODES,
            Contract.EXPRESSION_DEPTH,
            Contract.EVIDENCE_DEPENDENCIES,
            Contract.CANDIDATES_PER_FACT,
            Contract.PROVIDER_OBSERVATIONS.toLong(),
            Contract.PROVIDERS,
            Contract.DIAGNOSTICS,
            256,
            UInt64.fromBits(536_870_912L),
        )

    /** Representation and finite-work policy for BTF compact conversions and reports only. */
    val btfCompact =
        btf.copy(
            maxFactsValue = Int.MAX_VALUE,
            maxProbesPerFactValue = Int.MAX_VALUE,
            maxRootArtifactsValue = Int.MAX_VALUE,
            maxArtifactBytesValue = UInt64.fromBits(Long.MAX_VALUE),
            maxTotalArtifactBytesValue = UInt64.fromBits(Long.MAX_VALUE),
            maxBtfTypesValue = Int.MAX_VALUE,
            maxBtfNestingDepthValue = Int.MAX_VALUE,
            maxBtfStringBytesValue = UInt64.fromBits(Long.MAX_VALUE),
            maxEvidenceDependenciesValue = Int.MAX_VALUE,
            maxCandidatesPerFactValue = Int.MAX_VALUE,
            maxProviderObservationsValue = Long.MAX_VALUE,
            maxProvidersValue = Int.MAX_VALUE,
            maxDiagnosticsValue = Int.MAX_VALUE,
            maxVerificationIssuesValue = Int.MAX_VALUE,
            maxTemporaryBytesValue = UInt64.fromBits(Long.MAX_VALUE),
        )

    /** Caller-submitted immutable reports are constrained by representation, not parser budgets. */
    val merge =
        btf.copy(
            maxFactsValue = Int.MAX_VALUE,
            maxProbesPerFactValue = Int.MAX_VALUE,
            maxRootArtifactsValue = Int.MAX_VALUE,
            maxExpressionNodesValue = Int.MAX_VALUE,
            maxExpressionDepthValue = Int.MAX_VALUE,
            maxEvidenceDependenciesValue = Int.MAX_VALUE,
            maxCandidatesPerFactValue = Int.MAX_VALUE,
            maxProviderObservationsValue = Long.MAX_VALUE,
            maxProvidersValue = Int.MAX_VALUE,
            maxDiagnosticsValue = Int.MAX_VALUE,
            maxVerificationIssuesValue = Int.MAX_VALUE,
            maxBtfNestingDepthValue = Int.MAX_VALUE,
        )
}
