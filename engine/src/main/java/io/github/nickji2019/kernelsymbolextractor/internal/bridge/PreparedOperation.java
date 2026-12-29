package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SourceCapabilities;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind.*;
import static io.github.nickji2019.kernelsymbolextractor.internal.input.SourceCapabilities.*;

/** Default prepared bindings. Resource families alone never establish an applicable query. */
public enum PreparedOperation {
    TYPES(ProviderKind.BTF, Set.of(BTF), MEMBER_OFFSET, TYPE_SIZE, STRUCT_LAYOUT, ENUM_VALUE),
    NAMES(ProviderKind.SYMBOL, Set.of(SYMBOLS), SYMBOL_LOOKUP, SYMBOL_NEIGHBOR),
    OBJECTS(ProviderKind.STATIC_DATA, Set.of(IMAGE, ELF_DATA), INITIALIZED_OBJECT),
    TREES(ProviderKind.DEVICE_TREE, Set.of(TREE), DEVICE_TREE_NODE, DEVICE_TREE_PROPERTY,
            DEVICE_TREE_COMPATIBLE, DEVICE_TREE_MEMORY, DEVICE_TREE_RESERVED_MEMORY),
    PHYSICAL(ProviderKind.PHYSICAL_LAYOUT, Set.of(IOMEM), PHYSICAL_REGION,
            KERNEL_PHYSICAL_LOAD, KERNEL_PHYSICAL_OFFSET),
    // The coordinator matches configured targets and owns its own no-input outcome.
    RULES(ProviderKind.ARM64_DISASSEMBLY, Set.of(IMAGE));

    private static final EnumMap<ProviderKind, PreparedOperation> DEFAULTS =
            new EnumMap<>(ProviderKind.class);

    static {
        for (var operation : values()) DEFAULTS.put(operation.provider, operation);
    }

    public final ProviderKind provider;
    public final Set<SourceCapabilities> resources;
    private final Set<FactKind> facts;

    PreparedOperation(ProviderKind provider, Set<SourceCapabilities> resources, FactKind... facts) {
        this.provider = provider;
        this.resources = resources;
        this.facts = Set.of(facts);
    }

    public static boolean supports(ProviderKind kind, FactQuery<?> query) {
        return query != null && query.providers().allows(kind)
                && DEFAULTS.get(kind).facts.contains(query.factKind());
    }

    /** Legacy empty preparation attribution precedes query-specific binding. */
    public static List<ProviderKind> emptyProviders(SourceKind source, AnalysisRequest request) {
        var possible = SourceCapabilities.of(source);
        var kinds = new LinkedHashSet<ProviderKind>();
        for (var query : request.queries()) {
            for (var kind : query.providers().kinds()) {
                var operation = DEFAULTS.get(kind);
                if (operation != RULES && !java.util.Collections.disjoint(possible, operation.resources))
                    kinds.add(kind);
            }
        }
        return List.copyOf(kinds);
    }

    public static AddressSpace requestedSpace(FactQuery<?> query) {
        return query instanceof FactQuery.SymbolLookup lookup
                        ? lookup.addressSpace()
                        : query instanceof FactQuery.SymbolNeighbor neighbor
                                ? neighbor.addressSpace()
                                : null;
    }

    public static boolean acceptsSymbol(FactQuery<?> query, AddressSpace nativeSpace) {
        AddressSpace requested = requestedSpace(query);
        return query.scope().equals(FactScope.kernelImage())
                && requested != null
                && (requested == nativeSpace || requested == AddressSpace.TEXT_RELATIVE);
    }
}
