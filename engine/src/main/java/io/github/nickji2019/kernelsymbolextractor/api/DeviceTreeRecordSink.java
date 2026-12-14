package io.github.nickji2019.kernelsymbolextractor.api;

/** Receives tentative records for one caller-selected device-tree view. */
@FunctionalInterface
public interface DeviceTreeRecordSink {
    void accept(DeviceTreeRecord record) throws Exception;
}
