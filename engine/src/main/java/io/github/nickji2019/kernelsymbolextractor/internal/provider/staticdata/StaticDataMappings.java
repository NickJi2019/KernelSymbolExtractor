package io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Caller-declared offsets for this analysis. Repeated selections of a view remain separate reads. */
public final class StaticDataMappings {
    private final IdentityHashMap<Arm64Image, UInt64> offsets = new IdentityHashMap<>();

    /** Validate erased entries before external calls. Object bounds depend on the later facts. */
    public StaticDataMappings(Map<?, ?> declared) {
        for (var entry : declared.entrySet()) {
            if (!(entry.getKey() instanceof Arm64Image image)
                    || !(entry.getValue() instanceof UInt64 offset))
                throw new IllegalArgumentException("request.invalid");
            offsets.put(image, offset);
        }
    }

    private static boolean kernelObject(FactQuery<?> query) {
        return query instanceof FactQuery.InitializedObject && query.scope().equals(FactScope.kernelImage());
    }

    /** Only a selected, explicitly mapped Image needs the intermediate dependency report. */
    public boolean needed(AnalysisRequest planned, List<KernelResource> selected) {
        if (offsets.isEmpty() || planned.queries().stream().noneMatch(StaticDataMappings::kernelObject))
            return false;
        for (var resource : selected)
            if (resource instanceof Arm64Image image && offsets.containsKey(image)) return true;
        return false;
    }

    /** Bind after phase one. No mapping means no object read, even with usable dependencies. */
    public StaticDataInput.AndroidBootWithFacts inputFor(Arm64Image image, FactReport dependencies) {
        var offset = offsets.get(image);
        return offset == null ? null
                : new StaticDataInput.AndroidBootWithFacts(image.origin().root(), offset, dependencies);
    }

    /** Provider support may depend on this occurrence's bound input. */
    public static AnalysisRequest supportedRequest(
            AnalysisRequest planned, KernelEvidenceProvider<StaticDataInput> provider,
            StaticDataInput.AndroidBootWithFacts input) {
        var queries = new ArrayList<FactQuery<?>>();
        for (var query : planned.queries())
            if (kernelObject(query) && provider.supports(query, input)) queries.add(query);
        return queries.isEmpty() ? null : new AnalysisRequest(queries);
    }
}
