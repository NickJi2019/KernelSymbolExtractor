package io.github.nickji2019.kernelsymbolextractor

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection

/** Same-build CLI access to the package-private serial analyzer. No ownership transfer. */
@InternalEngineApi
internal object PreparedAnalysisAccess {
    @JvmStatic
    fun analyze(
        selection: PreparedSelection,
        rules: CodeRuleSet,
        resources: List<KernelResource>,
        offsets: Map<Arm64Image, UInt64>,
        trees: Map<DeviceTreeChild, FdtBlob>
    ) = KernelAnalyzer(rules).analyzePrepared(
        selection.graph.callerRequest, resources, offsets, trees, emptyList(), emptyList(),
        null, selection)
}
