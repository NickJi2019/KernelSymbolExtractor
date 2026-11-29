package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;

/** Immutable, ordered facts shared by direct, combined, and merge calls. */
public record AnalysisRequest(List<FactQuery<?>> queries) {
    public AnalysisRequest {
        queries = ModelSupport.copyList(queries, "queries");
        if (queries.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "queries");
        HashSet<String> keys = new HashSet<>();
        for (FactQuery<?> query : queries) if (!keys.add(query.key())) throw new ModelConstructionException(
                ModelConstructionException.Reason.DUPLICATE_KEY, "queries");
    }

    public static AnalysisRequest withObjectDependencies(List<FactQuery<?>> declared) {
        List<FactQuery<?>> checked = ModelSupport.copyList(declared, "declared");
        ArrayList<FactQuery<?>> expanded = new ArrayList<>();
        for (FactQuery<?> query : checked) {
            if (query instanceof FactQuery.InitializedObject object) {
                expanded.add(new FactQuery.StructLayout(object.key() + ".layout",
                        object.typeName(), object.verification()));
                expanded.add(new FactQuery.SymbolLookup(object.key() + ".symbol",
                        object.symbolName(), AddressSpace.TEXT_RELATIVE, object.verification()));
            }
            expanded.add(query);
        }
        return new AnalysisRequest(expanded);
    }

}
