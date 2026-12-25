package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import java.util.HashSet;
import java.util.List;

public record CodeCallArgumentReport(ResourceOrigin resourceOrigin, UInt64 textImageOffset,
        CodeCallArgumentTerminal terminal, List<CodeCallArgumentSite> sites,
        List<CodeCallArgumentDiagnostic> diagnostics) {
    public CodeCallArgumentReport {
        ModelSupport.require(resourceOrigin, "resourceOrigin"); ModelSupport.require(textImageOffset, "textImageOffset");
        ModelSupport.require(terminal, "terminal"); sites = ModelSupport.copyList(sites, "sites");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        HashSet<UInt64> pcs = new HashSet<>(); UInt64 previous = null;
        for (CodeCallArgumentSite site : sites) {
            if (!pcs.add(site.callPc()) || previous != null && previous.compareTo(site.callPc()) >= 0)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "siteOrder");
            previous = site.callPc();
        }
        if (terminal == CodeCallArgumentTerminal.COMPLETE && (!sites.isEmpty() || !diagnostics.isEmpty()))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "completeRequiresNoSites");
        if (terminal == CodeCallArgumentTerminal.PARTIAL && sites.isEmpty() && diagnostics.isEmpty())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "partialRequiresFrontier");
    }
}
