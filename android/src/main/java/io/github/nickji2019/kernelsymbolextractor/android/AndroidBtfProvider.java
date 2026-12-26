package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;

/**
 * Queries a prepared {@code BtfTable} or {@code Arm64Image}.
 * The caller keeps the resource's {@code PreparedResources} owner open
 * until the blocking call returns.
 */
public final class AndroidBtfProvider implements KernelEvidenceProvider<KernelResource> {
    private final KernelEvidenceProvider<KernelResource> delegate = KernelExtractors.btf();

    @Override
    public ProviderKind kind() {
        return delegate.kind();
    }

    @Override
    public boolean supports(FactQuery<?> query, KernelResource input) {
        return delegate.supports(query, input);
    }

    @Override
    public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, KernelResource input) {
        return delegate.extract(request, input);
    }
}
