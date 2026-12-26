package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Exact material selection; overlay order is caller supplied.
 */
public sealed interface DeviceTreeView permits DeviceTreeView.Base, DeviceTreeView.Overlay {
    static DeviceTreeView base(DeviceTreeChild child) {
        return new Base(child);
    }

    static DeviceTreeView overlay(DeviceTreeChild base, List<DeviceTreeChild> overlays) {
        return new Overlay(base, overlays);
    }

    DeviceTreeChild baseChild();

    record Base(DeviceTreeChild baseChild) implements DeviceTreeView {
        public Base {
            ModelSupport.require(baseChild, "baseChild");
        }
    }

    record Overlay(DeviceTreeChild baseChild, List<DeviceTreeChild> overlays) implements DeviceTreeView {
        public Overlay {
            ModelSupport.require(baseChild, "baseChild");
            overlays = ModelSupport.copyList(overlays, "overlays");
            if (overlays.isEmpty() || overlays.stream().anyMatch(item -> sameSelection(baseChild, item))
                    || hasDuplicateSelection(overlays))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "overlays");
        }

        private static boolean hasDuplicateSelection(List<DeviceTreeChild> children) {
            for (int i = 0; i < children.size(); i++)
                for (int j = i + 1; j < children.size(); j++) {
                    DeviceTreeChild left = children.get(i), right = children.get(j);
                    if (sameSelection(left, right)) return true;
                }
            return false;
        }

        private static boolean sameSelection(DeviceTreeChild left, DeviceTreeChild right) {
            return left.input() == right.input() && java.util.Objects.equals(left.childIndex(), right.childIndex())
                    && java.util.Objects.equals(left.elfOffset(), right.elfOffset())
                    && java.util.Objects.equals(left.elfTotalSize(), right.elfTotalSize());
        }
    }
}
