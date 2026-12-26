package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Set;

/**
 * Immutable, query-kind-aware description of the method that produced evidence.
 */
public record EvidenceMethod(ProviderKind providerKind, EvidenceFamily family,
                             StableCode recipeCode, Set<FactKind> supportedFactKinds) {
    public EvidenceMethod {
        ModelSupport.require(providerKind, "providerKind");
        ModelSupport.require(family, "family");
        ModelSupport.require(recipeCode, "recipeCode");
        supportedFactKinds = Set.copyOf(ModelSupport.require(supportedFactKinds, "supportedFactKinds"));
        if (supportedFactKinds.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "supportedFactKinds");
    }

    public static EvidenceMethod forQuery(ProviderKind provider, FactQuery<?> query) {
        ModelSupport.require(provider, "provider");
        ModelSupport.require(query, "query");
        String recipe = provider==ProviderKind.ARM64_DISASSEMBLY
                ? (query instanceof FactQuery.CodePredicate ? "code.caller.predicate" : "code.caller.member_offset") : switch (query.factKind()) {
            case CODE_PREDICATE -> "code.caller.predicate";
            case MEMBER_OFFSET -> "btf.member_offset";
            case TYPE_SIZE -> "btf.type_size";
            case STRUCT_LAYOUT -> "btf.struct_layout";
            case ENUM_VALUE -> "btf.enum_value";
            case SYMBOL_LOOKUP -> "symbol.lookup";
            case SYMBOL_NEIGHBOR -> "symbol.neighbor";
            case INITIALIZED_OBJECT -> "static.initialized_object";
            case DEVICE_TREE_NODE -> "device_tree.node";
            case DEVICE_TREE_PROPERTY -> "device_tree.property";
            case DEVICE_TREE_COMPATIBLE -> "device_tree.compatible";
            case DEVICE_TREE_MEMORY -> "device_tree.memory";
            case DEVICE_TREE_RESERVED_MEMORY -> "device_tree.reserved_memory";
            case PHYSICAL_REGION -> "physical_layout.firmware_memory_map.region";
            case KERNEL_PHYSICAL_LOAD -> "physical_layout.kernel_physical_load";
            case KERNEL_PHYSICAL_OFFSET -> "physical_layout.kernel_physical_offset";
        };
        EvidenceFamily family = ProviderProbeCatalog.family(provider);
        return new EvidenceMethod(provider, family,
                new StableCode(recipe), Set.of(query.factKind()));
    }

    public boolean supports(FactQuery<?> query) {
        return supportedFactKinds.contains(ModelSupport.require(query, "query").factKind());
    }

    public boolean supports(FactKind kind) {
        return supportedFactKinds.contains(ModelSupport.require(kind, "kind"));
    }
}
