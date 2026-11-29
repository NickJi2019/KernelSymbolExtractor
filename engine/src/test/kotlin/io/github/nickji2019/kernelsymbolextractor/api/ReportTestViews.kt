package io.github.nickji2019.kernelsymbolextractor.api

import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger

/** Keeps existing final-fact assertions explicit during the typed-report migration. */
internal fun ExtractionReport.facts(): Map<String, DerivedFactResult> = when (this) {
    is MergedReport -> facts()
    is ProviderExtractionReport -> {
        val checked = ReportMerger.merge(request(), listOf(this), StandardLimits.btf)
        (checked as ExtractionOutcome.Completed).report().facts()
    }
}

internal fun KernelReport.facts(): Map<String, DerivedFactResult> =
    (this as ExtractionReport).facts()
