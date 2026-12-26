/*
 * Consumes device-tree traversal records and may stop traversal by throwing.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

/** Receives tentative records for one caller-selected device-tree view. */
@FunctionalInterface
public interface DeviceTreeRecordSink {
    /**
     * Accepts one device-tree record; exceptions abort delivery.
     *
     * @param record device-tree record
     * @throws Exception when the record consumer fails while accepting the record
     */
    void accept(DeviceTreeRecord record) throws Exception;
}
