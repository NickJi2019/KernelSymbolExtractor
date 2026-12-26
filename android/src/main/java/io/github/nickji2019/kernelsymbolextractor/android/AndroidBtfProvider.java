/*
 * Provides the Android adapter for BTF-backed fact queries.
 */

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
 * Queries a prepared {@code BtfTable} or {@code Arm64Image}. The caller keeps the resource's {@code
 * PreparedResources} owner open until the blocking call returns.
 */
public final class AndroidBtfProvider implements KernelEvidenceProvider<KernelResource> {
    private final KernelEvidenceProvider<KernelResource> delegate = KernelExtractors.btf();

    /**
     * Returns the provider kind implemented by this Android adapter.
     *
     * @return provider kind identifying the implementation
     */
    @Override
    public ProviderKind kind() {
        return delegate.kind();
    }

    /**
     * Reports whether this provider can answer the query from the supplied kernel resource.
     *
     * @param query fact query to evaluate
     * @param input prepared input supplied to the provider
     * @return whether the provider supports the query and input
     */
    @Override
    public boolean supports(FactQuery<?> query, KernelResource input) {
        return delegate.supports(query, input);
    }

    /**
     * Extracts requested facts from the Android kernel resource and returns the provider outcome.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param input prepared input supplied to the provider
     * @return provider extraction outcome for the requested facts
     */
    @Override
    public ExtractionOutcome<ProviderFactReport> extract(
            AnalysisRequest request, KernelResource input) {
        return delegate.extract(request, input);
    }
}
