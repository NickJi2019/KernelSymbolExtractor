package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;

/** One selected tree occurrence, before ledger merging. The query retains the actual bound view. */
public record TreePropertyObservation(
        FactQuery.DeviceTreeProperty query, FactResult<?> result, boolean exactSourceBytes) {
    /** Planning and consumption must identify the same property, including its view. */
    public static FactQuery.DeviceTreeProperty physicalDependency(FactQuery<?> query) {
        DeviceTreeView view;
        if (query instanceof FactQuery.PhysicalRegion region) view = region.view();
        else if (query instanceof FactQuery.KernelPhysicalLoad load) view = load.view();
        else if (query instanceof FactQuery.KernelPhysicalOffset offset) view = offset.view();
        else return null;
        return FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload");
    }
}
