/*
 * Combines observations for one fact while enforcing configured candidate, evidence, and
 * verification limits.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.reconcile

/** Shared bounded-count signal used by provider collection paths. */
internal object EvidenceReconciler {
    /** Signals that a reconciliation count exceeded the supported representable range. */
    class LimitExceeded : RuntimeException()
}
