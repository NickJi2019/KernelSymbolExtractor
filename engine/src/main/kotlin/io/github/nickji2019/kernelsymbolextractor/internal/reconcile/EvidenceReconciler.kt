package io.github.nickji2019.kernelsymbolextractor.internal.reconcile



/** Shared bounded-count signal used by provider collection paths. */
internal object EvidenceReconciler {
    class LimitExceeded : RuntimeException()
}
