package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import java.util.ArrayList;
import java.util.List;

/** Declaration-only selection, shared by source planning, binding checks and prepared tree reads. */
public final class DeviceTreeSelection {
    private DeviceTreeSelection() {}

    /** Physical queries participate through their planned property, never as a second tree read. */
    public static DeviceTreeView selectedView(FactQuery<?> query) {
        if (!query.providers().allows(ProviderKind.DEVICE_TREE)) return null;
        if (query instanceof FactQuery.DeviceTreeNode node) return node.view();
        if (query instanceof FactQuery.DeviceTreeProperty property) return property.view();
        if (query instanceof FactQuery.DeviceTreeCompatible compatible) return compatible.view();
        if (query instanceof FactQuery.DeviceTreeMemory memory) return memory.view();
        if (query instanceof FactQuery.DeviceTreeReservedMemory reserved) return reserved.view();
        return null;
    }

    /** Returns the device-tree children selected by the view, in overlay application order. */
    public static List<DeviceTreeChild> selectedChildren(DeviceTreeView view) {
        if (view instanceof DeviceTreeView.Base) return List.of(view.baseChild());
        DeviceTreeView.Overlay overlay = (DeviceTreeView.Overlay) view;
        ArrayList<DeviceTreeChild> selected = new ArrayList<>(overlay.overlays().size() + 1);
        selected.add(overlay.baseChild());
        selected.addAll(overlay.overlays());
        return selected;
    }
}
