/*
 * Provides package-local access to the legacy device tree scan for tests.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

import java.util.List;

/** Test-only access to the pre-A3d root scanner for fixed regression comparisons. */
public final class LegacyDeviceTreeScanTestAccess {
    /** Prevents construction of this test access utility. */
    private LegacyDeviceTreeScanTestAccess() {}

    /** Runs the legacy device tree scan against prepared views and a record sink. */
    public static ExtractionOutcome<AnalysisSummary> scan(
            DeviceTreeView view, List<KernelInput> inputs, DeviceTreeRecordSink sink) {
        return EngineBridge.scanDeviceTreeLegacy(view, inputs, sink);
    }
}
