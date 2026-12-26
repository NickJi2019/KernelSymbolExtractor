/*
 * Bridges request and report validation between public and internal model APIs.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;

import java.util.concurrent.CancellationException;

/** Per-call cancellation boundary for merge validation shared with the engine. */
public final class MergeValidationBridge {
    /** Prevents construction of the static validation bridge. */
    private MergeValidationBridge() {}

    /**
     * Validates with caller cancellation while retaining the validator's established result codes.
     */
    public static StableCode validateRequest(
            ExtractionRequestSet request, RequestContractValidator.Limits limits) {
        if (request == null || limits == null)
            return RequestContractValidator.validate(request, limits);
        checkInterrupted();
        return RequestContractValidator.validate(
                request, limits, MergeValidationBridge::checkInterrupted);
    }

    /** Validates a provider report; null inputs remain an ordinary false result. */
    public static boolean validateProvider(ExtractionRequestSet request, ProviderReport provider) {
        if (request == null || provider == null)
            return ProviderReportContractValidator.valid(request, provider);
        checkInterrupted();
        return ProviderReportContractValidator.valid(
                request, provider, MergeValidationBridge::checkInterrupted);
    }

    /** Checks thread interruption and fails validation when cancellation is requested. */
    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted())
            throw new CancellationException("merge validation cancelled");
    }
}
