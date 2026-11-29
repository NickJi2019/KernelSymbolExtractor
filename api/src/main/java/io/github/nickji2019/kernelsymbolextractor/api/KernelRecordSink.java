package io.github.nickji2019.kernelsymbolextractor.api;

/** Receives records synchronously on the thread calling scan; candidates stay tentative until terminal records. */
@FunctionalInterface
public interface KernelRecordSink {
    void accept(KernelRecord record) throws Exception;
}
