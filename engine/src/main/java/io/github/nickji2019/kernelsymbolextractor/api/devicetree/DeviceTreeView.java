/*
 * Describes either a base device tree or a base combined with overlays.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** Exact material selection; overlay order is caller supplied. */
public sealed interface DeviceTreeView permits DeviceTreeView.Base, DeviceTreeView.Overlay {
    /**
     * Creates a view containing only the selected base child.
     *
     * @param child device-tree child
     * @return selected device-tree view or child
     */
    static DeviceTreeView base(DeviceTreeChild child) {
        return new Base(child);
    }

    /**
     * Creates a view applying overlays to the selected base child in order.
     *
     * @param base base device-tree child
     * @param overlays overlay children
     * @return device-tree view applying the overlays to the selected base child
     */
    static DeviceTreeView overlay(DeviceTreeChild base, List<DeviceTreeChild> overlays) {
        return new Overlay(base, overlays);
    }

    /**
     * Returns the selected base device-tree child.
     *
     * @return selected base device-tree child
     */
    DeviceTreeChild baseChild();

    /**
     * Represents a view of an unmodified base child.
     *
     * @param baseChild base child
     */
    record Base(DeviceTreeChild baseChild) implements DeviceTreeView {
        /** Requires a valid base child selection. */
        public Base {
            ModelSupport.require(baseChild, "baseChild");
        }
    }

    /**
     * Represents a base child with overlays applied in their declared order.
     *
     * @param baseChild base child
     * @param overlays overlay children
     */
    record Overlay(DeviceTreeChild baseChild, List<DeviceTreeChild> overlays)
            implements DeviceTreeView {
        /** Requires a base child, immutable overlays, and no repeated child selection. */
        public Overlay {
            ModelSupport.require(baseChild, "baseChild");
            overlays = ModelSupport.copyList(overlays, "overlays");
            if (overlays.isEmpty()
                    || overlays.stream().anyMatch(item -> sameSelection(baseChild, item))
                    || hasDuplicateSelection(overlays))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "overlays");
        }

        /** Detects duplicate child selections within a view. */
        private static boolean hasDuplicateSelection(List<DeviceTreeChild> children) {
            for (int i = 0; i < children.size(); i++)
                for (int j = i + 1; j < children.size(); j++) {
                    DeviceTreeChild left = children.get(i), right = children.get(j);
                    if (sameSelection(left, right)) return true;
                }
            return false;
        }

        /** Checks whether two child selections identify the same input region. */
        private static boolean sameSelection(DeviceTreeChild left, DeviceTreeChild right) {
            return left.input() == right.input()
                    && java.util.Objects.equals(left.childIndex(), right.childIndex())
                    && java.util.Objects.equals(left.elfOffset(), right.elfOffset())
                    && java.util.Objects.equals(left.elfTotalSize(), right.elfTotalSize());
        }
    }
}
