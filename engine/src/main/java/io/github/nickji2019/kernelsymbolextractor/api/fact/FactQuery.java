package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;

import java.util.List;

/**
 * A typed fact request whose identity is its immutable query semantics.
 */
public sealed interface FactQuery<T extends FactValue> permits FactQuery.MemberOffset,
        FactQuery.TypeSize, FactQuery.StructLayout, FactQuery.EnumValue, FactQuery.SymbolLookup,
        FactQuery.SymbolNeighbor, FactQuery.InitializedObject, FactQuery.DeviceTreeNode,
        FactQuery.DeviceTreeProperty, FactQuery.DeviceTreeCompatible, FactQuery.DeviceTreeMemory,
        FactQuery.DeviceTreeReservedMemory, FactQuery.PhysicalRegion,
        FactQuery.KernelPhysicalLoad, FactQuery.KernelPhysicalOffset, FactQuery.CodePredicate {
    static CodePredicate codePredicate(String key) {
        return new CodePredicate(FactScope.kernelImage(), key, defaults());
    }

    static CodePredicate codePredicate(String key, VerificationPolicy policy) {
        return new CodePredicate(FactScope.kernelImage(), key, policy);
    }

    static CodePredicate codePredicate(String key, ProviderKind... providers) {
        return new CodePredicate(FactScope.kernelImage(), key, defaults(), ProviderSelection.of(providers));
    }

    static CodePredicate codePredicate(FactScope scope, String key, VerificationPolicy policy) {
        return new CodePredicate(scope, key, policy);
    }

    static MemberOffset memberOffset(String typeName, String memberName) {
        return memberOffset(FactScope.kernelImage(), typeName, List.of(memberName), defaults());
    }

    static MemberOffset memberOffset(String typeName, String memberName, VerificationPolicy policy) {
        return memberOffset(FactScope.kernelImage(), typeName, List.of(memberName), policy);
    }

    static MemberOffset memberOffset(String typeName, List<String> memberPath, VerificationPolicy policy) {
        return memberOffset(FactScope.kernelImage(), typeName, memberPath, policy);
    }

    static MemberOffset memberOffset(FactScope scope, String typeName, String memberName) {
        return memberOffset(scope, typeName, List.of(memberName), defaults());
    }

    static MemberOffset memberOffset(FactScope scope, String typeName, List<String> memberPath,
                                     VerificationPolicy policy) {
        return new MemberOffset(scope, typeName, memberPath, policy);
    }

    static TypeSize typeSize(String typeName) {
        return typeSize(FactScope.kernelImage(), typeName, defaults());
    }

    static TypeSize typeSize(String typeName, VerificationPolicy policy) {
        return typeSize(FactScope.kernelImage(), typeName, policy);
    }

    static TypeSize typeSize(FactScope scope, String typeName) {
        return typeSize(scope, typeName, defaults());
    }

    static TypeSize typeSize(FactScope scope, String typeName, VerificationPolicy policy) {
        return new TypeSize(scope, typeName, policy);
    }

    static StructLayout structLayout(String typeName) {
        return structLayout(FactScope.kernelImage(), typeName, defaults());
    }

    static StructLayout structLayout(String typeName, VerificationPolicy policy) {
        return structLayout(FactScope.kernelImage(), typeName, policy);
    }

    static StructLayout structLayout(FactScope scope, String typeName, VerificationPolicy policy) {
        return new StructLayout(scope, typeName, policy);
    }

    static EnumValue enumValue(String typeName, String memberName) {
        return enumValue(FactScope.kernelImage(), typeName, memberName, defaults());
    }

    static EnumValue enumValue(String typeName, String memberName, VerificationPolicy policy) {
        return enumValue(FactScope.kernelImage(), typeName, memberName, policy);
    }

    static EnumValue enumValue(FactScope scope, String typeName, String memberName,
                               VerificationPolicy policy) {
        return new EnumValue(scope, typeName, memberName, policy);
    }

    static SymbolLookup symbol(String symbolName, AddressSpace addressSpace) {
        return symbol(FactScope.kernelImage(), symbolName, addressSpace, SymbolFilter.any(), defaults());
    }

    static SymbolLookup symbol(String symbolName, AddressSpace addressSpace, VerificationPolicy policy) {
        return symbol(FactScope.kernelImage(), symbolName, addressSpace, SymbolFilter.any(), policy);
    }

    static SymbolLookup symbol(String symbolName, AddressSpace addressSpace, SymbolFilter filter,
                               VerificationPolicy policy) {
        return symbol(FactScope.kernelImage(), symbolName, addressSpace, filter, policy);
    }

    static SymbolLookup symbol(FactScope scope, String symbolName, AddressSpace addressSpace) {
        return symbol(scope, symbolName, addressSpace, SymbolFilter.any(), defaults());
    }

    static SymbolLookup symbol(FactScope scope, String symbolName, AddressSpace addressSpace,
                               VerificationPolicy policy) {
        return symbol(scope, symbolName, addressSpace, SymbolFilter.any(), policy);
    }

    static SymbolLookup symbol(FactScope scope, String symbolName, AddressSpace addressSpace,
                               SymbolFilter filter, VerificationPolicy policy) {
        return new SymbolLookup(scope, symbolName, addressSpace, filter, policy);
    }

    static SymbolLookup sectionSymbol(FactScope.KernelModule scope, String symbolName,
                                      String sectionName, SymbolFilter filter, VerificationPolicy policy) {
        return new SymbolLookup(scope, symbolName, AddressSpace.SECTION_RELATIVE,
                java.util.Optional.of(sectionName), filter, policy);
    }

    static SymbolNeighbor symbolNeighbor(UInt64 target, AddressSpace addressSpace,
                                         SymbolNeighborDirection direction) {
        return new SymbolNeighbor(FactScope.kernelImage(), target, addressSpace, direction,
                SymbolFilter.any(), defaults());
    }

    static InitializedObject initializedObject(String symbolName, String typeName) {
        return initializedObject(FactScope.kernelImage(), symbolName, typeName, defaults());
    }

    static InitializedObject initializedObject(String symbolName, String typeName, VerificationPolicy policy) {
        return initializedObject(FactScope.kernelImage(), symbolName, typeName, policy);
    }

    static InitializedObject initializedObject(FactScope scope, String symbolName, String typeName,
                                               VerificationPolicy policy) {
        return new InitializedObject(scope, symbolName, typeName, policy);
    }

    static DeviceTreeNode deviceTreeNode(DeviceTreeView view, String path) {
        return new DeviceTreeNode(FactScope.kernelImage(), view, path);
    }

    static DeviceTreeProperty deviceTreeProperty(DeviceTreeView view, String path, String propertyName) {
        return new DeviceTreeProperty(FactScope.kernelImage(), view, path, propertyName);
    }

    static DeviceTreeCompatible deviceTreeCompatible(DeviceTreeView view, String path) {
        return new DeviceTreeCompatible(FactScope.kernelImage(), view, path);
    }

    static DeviceTreeMemory deviceTreeMemory(DeviceTreeView view) {
        return new DeviceTreeMemory(FactScope.kernelImage(), view);
    }

    static DeviceTreeReservedMemory deviceTreeReservedMemory(DeviceTreeView view) {
        return new DeviceTreeReservedMemory(FactScope.kernelImage(), view);
    }

    static PhysicalRegion physicalRegion(DeviceTreeView view, String label) {
        return new PhysicalRegion(FactScope.kernelImage(), view, label);
    }

    static KernelPhysicalLoad kernelPhysicalLoad(DeviceTreeView view) {
        return new KernelPhysicalLoad(FactScope.kernelImage(), view);
    }

    static KernelPhysicalOffset kernelPhysicalOffset(DeviceTreeView view) {
        return new KernelPhysicalOffset(FactScope.kernelImage(), view);
    }

    static MemberOffset memberOffset(String typeName, String memberName, ProviderKind... providers) {
        return new MemberOffset(FactScope.kernelImage(), typeName, List.of(memberName), defaults(), ProviderSelection.of(providers));
    }

    static TypeSize typeSize(String typeName, ProviderKind... providers) {
        return new TypeSize(FactScope.kernelImage(), typeName, defaults(), ProviderSelection.of(providers));
    }

    static StructLayout structLayout(String typeName, ProviderKind... providers) {
        return new StructLayout(FactScope.kernelImage(), typeName, defaults(), ProviderSelection.of(providers));
    }

    static EnumValue enumValue(String typeName, String memberName, ProviderKind... providers) {
        return new EnumValue(FactScope.kernelImage(), typeName, memberName, defaults(), ProviderSelection.of(providers));
    }

    static SymbolLookup symbol(String symbolName, AddressSpace addressSpace, ProviderKind... providers) {
        return new SymbolLookup(FactScope.kernelImage(), symbolName, addressSpace, java.util.Optional.empty(), SymbolFilter.any(), defaults(), ProviderSelection.of(providers));
    }

    static InitializedObject initializedObject(String symbolName, String typeName, ProviderKind... providers) {
        return new InitializedObject(FactScope.kernelImage(), symbolName, typeName, defaults(), ProviderSelection.of(providers));
    }

    private static VerificationPolicy defaults() {
        return new VerificationPolicy.RequireIndependentFamilies(1);
    }

    private static String requireDeviceTreePath(String path, String field) {
        ModelSupport.requireString(path, field);
        if (!path.startsWith("/") || path.length() > 1 && (path.endsWith("/")
                || java.util.Arrays.stream(path.substring(1).split("/", -1))
                .anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        return path;
    }

    private static String requireDeviceTreeName(String name, String field) {
        ModelSupport.requireString(name, field);
        if (name.isEmpty() || name.indexOf('/') >= 0 || name.indexOf('\0') >= 0
                || name.equals(".") || name.equals(".."))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        return name;
    }

    private static void requireKernelImageScope(FactScope scope) {
        ModelSupport.require(scope, "scope");
        if (!(scope instanceof FactScope.KernelImage))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "scope");
    }

    private static String requirePhysicalLabel(String label, String field) {
        ModelSupport.require(label, field);
        if (label.isEmpty() || label.length() > 32)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        for (int index = 0; index < label.length(); index++) {
            char character = label.charAt(index);
            if (character < 0x20 || character > 0x7e)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        }
        return label;
    }

    FactScope scope();

    ProviderSelection providers();

    Class<T> valueClass();

    default FactKind factKind() {
        if (this instanceof CodePredicate) return FactKind.CODE_PREDICATE;
        if (this instanceof MemberOffset) return FactKind.MEMBER_OFFSET;
        if (this instanceof TypeSize) return FactKind.TYPE_SIZE;
        if (this instanceof StructLayout) return FactKind.STRUCT_LAYOUT;
        if (this instanceof EnumValue) return FactKind.ENUM_VALUE;
        if (this instanceof SymbolLookup) return FactKind.SYMBOL_LOOKUP;
        if (this instanceof SymbolNeighbor) return FactKind.SYMBOL_NEIGHBOR;
        if (this instanceof InitializedObject) return FactKind.INITIALIZED_OBJECT;
        if (this instanceof DeviceTreeNode) return FactKind.DEVICE_TREE_NODE;
        if (this instanceof DeviceTreeProperty) return FactKind.DEVICE_TREE_PROPERTY;
        if (this instanceof DeviceTreeCompatible) return FactKind.DEVICE_TREE_COMPATIBLE;
        if (this instanceof DeviceTreeMemory) return FactKind.DEVICE_TREE_MEMORY;
        if (this instanceof DeviceTreeReservedMemory) return FactKind.DEVICE_TREE_RESERVED_MEMORY;
        if (this instanceof PhysicalRegion) return FactKind.PHYSICAL_REGION;
        if (this instanceof KernelPhysicalLoad) return FactKind.KERNEL_PHYSICAL_LOAD;
        return FactKind.KERNEL_PHYSICAL_OFFSET;
    }

    /** Boolean observation of a caller-declared code relation; no candidate means unknown or unavailable. */
    record CodePredicate(FactScope scope, String key, VerificationPolicy verification,
                         ProviderSelection providers) implements FactQuery<FactValue.FlagValue> {
        public CodePredicate(FactScope scope, String key, VerificationPolicy verification) {
            this(scope, key, verification, ProviderSelection.allApplicable());
        }
        public CodePredicate {
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(key, "key");
            if(key.isEmpty()) throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,"key");
            ModelSupport.require(verification, "verification");
            ModelSupport.require(providers, "providers");
        }
        @Override public Class<FactValue.FlagValue> valueClass() { return FactValue.FlagValue.class; }
    }

    record MemberOffset(FactScope scope, String typeName, List<String> memberPath,
                        VerificationPolicy verification, ProviderSelection providers)
            implements FactQuery<FactValue.OffsetValue> {
        public MemberOffset(FactScope scope, String typeName, List<String> memberPath,
                            VerificationPolicy verification) {
            this(scope, typeName, memberPath, verification, ProviderSelection.allApplicable());
        }

        public MemberOffset {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            memberPath = ModelSupport.copyList(memberPath, "memberPath");
            if (memberPath.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
            memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
            ModelSupport.require(verification, "verification");
        }

        @Override
        public Class<FactValue.OffsetValue> valueClass() {
            return FactValue.OffsetValue.class;
        }
    }

    record TypeSize(FactScope scope, String typeName, VerificationPolicy verification, ProviderSelection providers)
            implements FactQuery<FactValue.OffsetValue> {
        public TypeSize(FactScope scope, String typeName, VerificationPolicy verification) {
            this(scope, typeName, verification, ProviderSelection.allApplicable());
        }

        public TypeSize {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        @Override
        public Class<FactValue.OffsetValue> valueClass() {
            return FactValue.OffsetValue.class;
        }
    }

    record StructLayout(FactScope scope, String typeName, VerificationPolicy verification, ProviderSelection providers)
            implements FactQuery<FactValue.StructLayoutValue> {
        public StructLayout(FactScope scope, String typeName, VerificationPolicy verification) {
            this(scope, typeName, verification, ProviderSelection.allApplicable());
        }

        public StructLayout {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        @Override
        public Class<FactValue.StructLayoutValue> valueClass() {
            return FactValue.StructLayoutValue.class;
        }
    }

    record EnumValue(FactScope scope, String typeName, String memberName, VerificationPolicy verification,
                     ProviderSelection providers)
            implements FactQuery<FactValue.SignedValue> {
        public EnumValue(FactScope scope, String typeName, String memberName, VerificationPolicy verification) {
            this(scope, typeName, memberName, verification, ProviderSelection.allApplicable());
        }

        public EnumValue {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.requireString(memberName, "memberName");
            ModelSupport.require(verification, "verification");
        }

        @Override
        public Class<FactValue.SignedValue> valueClass() {
            return FactValue.SignedValue.class;
        }
    }

    record SymbolLookup(FactScope scope, String symbolName, AddressSpace addressSpace,
                        java.util.Optional<String> sectionName, SymbolFilter filter, VerificationPolicy verification,
                        ProviderSelection providers)
            implements FactQuery<FactValue.AddressValue> {
        public SymbolLookup(FactScope scope, String symbolName, AddressSpace addressSpace,
                            java.util.Optional<String> sectionName, SymbolFilter filter, VerificationPolicy verification) {
            this(scope, symbolName, addressSpace, sectionName, filter, verification, ProviderSelection.allApplicable());
        }

        public SymbolLookup(FactScope scope, String symbolName, AddressSpace addressSpace,
                            SymbolFilter filter, VerificationPolicy verification) {
            this(scope, symbolName, addressSpace, java.util.Optional.empty(), filter, verification);
        }

        public SymbolLookup(FactScope scope, String symbolName, AddressSpace addressSpace,
                            VerificationPolicy verification) {
            this(scope, symbolName, addressSpace, java.util.Optional.empty(), SymbolFilter.any(), verification);
        }

        public SymbolLookup {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireSymbolText(symbolName, "symbolName");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(sectionName, "sectionName");
            sectionName.ifPresent(value -> ModelSupport.requireSymbolText(value, "sectionName"));
            ModelSupport.require(filter, "filter");
            ModelSupport.require(verification, "verification");
            if ((addressSpace == AddressSpace.SECTION_RELATIVE) != sectionName.isPresent()
                    || (addressSpace == AddressSpace.SECTION_RELATIVE && !(scope instanceof FactScope.KernelModule)))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "scope");
        }

        @Override
        public Class<FactValue.AddressValue> valueClass() {
            return FactValue.AddressValue.class;
        }
    }

    record SymbolNeighbor(FactScope scope, UInt64 target, AddressSpace addressSpace,
                          SymbolNeighborDirection direction, SymbolFilter filter, VerificationPolicy verification,
                          ProviderSelection providers)
            implements FactQuery<FactValue.SymbolNeighborValue> {
        public SymbolNeighbor(FactScope scope, UInt64 target, AddressSpace addressSpace,
                              SymbolNeighborDirection direction, SymbolFilter filter, VerificationPolicy verification) {
            this(scope, target, addressSpace, direction, filter, verification, ProviderSelection.allApplicable());
        }

        public SymbolNeighbor {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(target, "target");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
            ModelSupport.require(verification, "verification");
            if (scope instanceof FactScope.KernelModule && addressSpace == AddressSpace.SECTION_RELATIVE)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "addressSpace");
        }

        @Override
        public Class<FactValue.SymbolNeighborValue> valueClass() {
            return FactValue.SymbolNeighborValue.class;
        }
    }

    record InitializedObject(FactScope scope, String symbolName, String typeName,
                             VerificationPolicy verification, ProviderSelection providers)
            implements FactQuery<FactValue.InitializedObjectValue> {
        public InitializedObject(FactScope scope, String symbolName, String typeName,
                                 VerificationPolicy verification) {
            this(scope, symbolName, typeName, verification, ProviderSelection.allApplicable());
        }

        public InitializedObject {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        @Override
        public Class<FactValue.InitializedObjectValue> valueClass() {
            return FactValue.InitializedObjectValue.class;
        }
    }

    record DeviceTreeNode(FactScope scope, DeviceTreeView view, String path, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeNodeValue> {
        public DeviceTreeNode(FactScope scope, DeviceTreeView view, String path) {
            this(scope, view, path, ProviderSelection.allApplicable());
        }

        public DeviceTreeNode {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
        }

        @Override
        public Class<FactValue.DeviceTreeNodeValue> valueClass() {
            return FactValue.DeviceTreeNodeValue.class;
        }
    }

    record DeviceTreeProperty(FactScope scope, DeviceTreeView view, String path, String propertyName,
                              ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreePropertyValue> {
        public DeviceTreeProperty(FactScope scope, DeviceTreeView view, String path, String propertyName) {
            this(scope, view, path, propertyName, ProviderSelection.allApplicable());
        }

        public DeviceTreeProperty {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
            propertyName = requireDeviceTreeName(propertyName, "propertyName");
        }

        @Override
        public Class<FactValue.DeviceTreePropertyValue> valueClass() {
            return FactValue.DeviceTreePropertyValue.class;
        }
    }

    record DeviceTreeCompatible(FactScope scope, DeviceTreeView view, String path, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeCompatibleValue> {
        public DeviceTreeCompatible(FactScope scope, DeviceTreeView view, String path) {
            this(scope, view, path, ProviderSelection.allApplicable());
        }

        public DeviceTreeCompatible {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
        }

        @Override
        public Class<FactValue.DeviceTreeCompatibleValue> valueClass() {
            return FactValue.DeviceTreeCompatibleValue.class;
        }
    }

    record DeviceTreeMemory(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeMemoryValue> {
        public DeviceTreeMemory(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        public DeviceTreeMemory {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
        }

        @Override
        public Class<FactValue.DeviceTreeMemoryValue> valueClass() {
            return FactValue.DeviceTreeMemoryValue.class;
        }
    }

    record DeviceTreeReservedMemory(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeReservedMemoryValue> {
        public DeviceTreeReservedMemory(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        public DeviceTreeReservedMemory {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
        }

        @Override
        public Class<FactValue.DeviceTreeReservedMemoryValue> valueClass() {
            return FactValue.DeviceTreeReservedMemoryValue.class;
        }
    }

    record PhysicalRegion(FactScope scope, DeviceTreeView view, String label, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalRegionValue> {
        public PhysicalRegion(FactScope scope, DeviceTreeView view, String label) {
            this(scope, view, label, ProviderSelection.allApplicable());
        }

        public PhysicalRegion {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
            label = requirePhysicalLabel(label, "label");
        }

        @Override
        public Class<FactValue.PhysicalRegionValue> valueClass() {
            return FactValue.PhysicalRegionValue.class;
        }
    }

    record KernelPhysicalLoad(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalAddressValue> {
        public KernelPhysicalLoad(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        public KernelPhysicalLoad {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
        }

        @Override
        public Class<FactValue.PhysicalAddressValue> valueClass() {
            return FactValue.PhysicalAddressValue.class;
        }
    }

    record KernelPhysicalOffset(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalAddressValue> {
        public KernelPhysicalOffset(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        public KernelPhysicalOffset {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
        }

        @Override
        public Class<FactValue.PhysicalAddressValue> valueClass() {
            return FactValue.PhysicalAddressValue.class;
        }
    }
}
