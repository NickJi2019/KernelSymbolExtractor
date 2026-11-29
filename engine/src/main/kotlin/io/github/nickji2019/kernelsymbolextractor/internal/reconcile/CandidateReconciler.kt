package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

import io.github.nickji2019.kernelsymbolextractor.api.*

/** Engine bridge to the single API-owned candidate projection. */
internal object CandidateReconciler {
    fun reconcile(request: ExtractionRequestSet, producer: ExtractorBuildIdentity,
        runs: List<ProviderAttempt>): RecognitionReport = RecognitionReport(request, producer, runs)
}
