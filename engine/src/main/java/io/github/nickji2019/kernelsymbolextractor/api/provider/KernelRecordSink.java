/*
 * Consumes ordered kernel records emitted by a streaming provider.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

/**
 * Receives records synchronously on the thread calling scan; candidates stay tentative until
 * terminal records.
 */
@FunctionalInterface
public interface KernelRecordSink {
    /**
     * Accepts one record from a provider's ordered evidence stream.
     *
     * @param record kernel record to emit
     * @throws Exception failure raised while accepting the record
     */
    void accept(KernelRecord record) throws Exception;
}
