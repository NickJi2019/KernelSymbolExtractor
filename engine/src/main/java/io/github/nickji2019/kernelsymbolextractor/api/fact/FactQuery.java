/*
 * Defines immutable typed requests for kernel layout, symbol, predicate, initialized-object, and
 * device-tree facts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeTarget;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberTarget;
import io.github.nickji2019.kernelsymbolextractor.api.code.PredicateTarget;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;

import java.util.List;

/**
 * A typed fact request whose identity is its immutable query semantics.
 *
 * @param <T> fact value subtype
 */
public sealed interface FactQuery<T extends FactValue>
        permits FactQuery.MemberOffset,
                FactQuery.TypeSize,
                FactQuery.StructLayout,
                FactQuery.EnumValue,
                FactQuery.SymbolLookup,
                FactQuery.SymbolNeighbor,
                FactQuery.InitializedObject,
                FactQuery.DeviceTreeNode,
                FactQuery.DeviceTreeProperty,
                FactQuery.DeviceTreeCompatible,
                FactQuery.DeviceTreeMemory,
                FactQuery.DeviceTreeReservedMemory,
                FactQuery.PhysicalRegion,
                FactQuery.KernelPhysicalLoad,
                FactQuery.KernelPhysicalOffset,
                FactQuery.CodePredicate {
    /**
     * Returns whether this kernel-image query describes the rule target. A null target never
     * matches. Provider selection is checked separately.
     *
     * @param target rule target to compare with this query, or null for no match
     * @return whether this query matches the code target
     */
    default boolean matchesCodeTarget(CodeTarget target) {
        if (!scope().equals(FactScope.kernelImage())) return false;
        if (this instanceof MemberOffset member && target instanceof MemberTarget declared) {
            return member.typeName().equals(declared.typeName())
                    && member.memberPath().equals(declared.memberPath());
        }
        return this instanceof CodePredicate predicate
                && target instanceof PredicateTarget declared
                && predicate.key().equals(declared.key());
    }

    /**
     * Creates a kernel-image predicate query with the default independent-family verification
     * policy.
     *
     * @param key code target key
     * @return code predicate query
     */
    static CodePredicate codePredicate(String key) {
        return new CodePredicate(FactScope.kernelImage(), key, defaults());
    }

    /**
     * Creates a kernel-image predicate query using the supplied verification policy.
     *
     * @param key code target key
     * @param policy verification policy
     * @return code predicate query
     */
    static CodePredicate codePredicate(String key, VerificationPolicy policy) {
        return new CodePredicate(FactScope.kernelImage(), key, policy);
    }

    /**
     * Creates a kernel-image predicate query restricted to the selected providers and using the
     * default verification policy.
     *
     * @param key code target key
     * @param providers selected provider kinds
     * @return code predicate query
     */
    static CodePredicate codePredicate(String key, ProviderKind... providers) {
        return new CodePredicate(
                FactScope.kernelImage(), key, defaults(), ProviderSelection.of(providers));
    }

    /**
     * Creates a predicate query for the given scope and verification policy.
     *
     * @param scope scope of the fact query
     * @param key code target key
     * @param policy verification policy
     * @return code predicate query
     */
    static CodePredicate codePredicate(FactScope scope, String key, VerificationPolicy policy) {
        return new CodePredicate(scope, key, policy);
    }

    /**
     * Creates a kernel-image member-offset query for one direct member with the default
     * verification policy.
     *
     * @param typeName type name
     * @param memberName member name
     * @return member offset query
     */
    static MemberOffset memberOffset(String typeName, String memberName) {
        return memberOffset(FactScope.kernelImage(), typeName, List.of(memberName), defaults());
    }

    /**
     * Creates a kernel-image member-offset query for one direct member using the supplied
     * verification policy.
     *
     * @param typeName type name
     * @param memberName member name
     * @param policy verification policy
     * @return member offset query
     */
    static MemberOffset memberOffset(
            String typeName, String memberName, VerificationPolicy policy) {
        return memberOffset(FactScope.kernelImage(), typeName, List.of(memberName), policy);
    }

    /**
     * Creates a kernel-image member-offset query for the specified member path and verification
     * policy.
     *
     * @param typeName type name
     * @param memberPath member path from the containing type
     * @param policy verification policy
     * @return member offset query
     */
    static MemberOffset memberOffset(
            String typeName, List<String> memberPath, VerificationPolicy policy) {
        return memberOffset(FactScope.kernelImage(), typeName, memberPath, policy);
    }

    /**
     * Creates a scoped member-offset query for one direct member with the default verification
     * policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param memberName member name
     * @return member offset query
     */
    static MemberOffset memberOffset(FactScope scope, String typeName, String memberName) {
        return memberOffset(scope, typeName, List.of(memberName), defaults());
    }

    /**
     * Creates a scoped member-offset query for the specified member path and verification policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param memberPath member path from the containing type
     * @param policy verification policy
     * @return member offset query
     */
    static MemberOffset memberOffset(
            FactScope scope, String typeName, List<String> memberPath, VerificationPolicy policy) {
        return new MemberOffset(scope, typeName, memberPath, policy);
    }

    /**
     * Creates a kernel-image type-size query with the default verification policy.
     *
     * @param typeName type name
     * @return type size query
     */
    static TypeSize typeSize(String typeName) {
        return typeSize(FactScope.kernelImage(), typeName, defaults());
    }

    /**
     * Creates a kernel-image type-size query using the supplied verification policy.
     *
     * @param typeName type name
     * @param policy verification policy
     * @return type size query
     */
    static TypeSize typeSize(String typeName, VerificationPolicy policy) {
        return typeSize(FactScope.kernelImage(), typeName, policy);
    }

    /**
     * Creates a scoped type-size query with the default verification policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @return type size query
     */
    static TypeSize typeSize(FactScope scope, String typeName) {
        return typeSize(scope, typeName, defaults());
    }

    /**
     * Creates a scoped type-size query using the supplied verification policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param policy verification policy
     * @return type size query
     */
    static TypeSize typeSize(FactScope scope, String typeName, VerificationPolicy policy) {
        return new TypeSize(scope, typeName, policy);
    }

    /**
     * Creates a kernel-image struct-layout query with the default verification policy.
     *
     * @param typeName type name
     * @return structure layout query
     */
    static StructLayout structLayout(String typeName) {
        return structLayout(FactScope.kernelImage(), typeName, defaults());
    }

    /**
     * Creates a kernel-image struct-layout query using the supplied verification policy.
     *
     * @param typeName type name
     * @param policy verification policy
     * @return structure layout query
     */
    static StructLayout structLayout(String typeName, VerificationPolicy policy) {
        return structLayout(FactScope.kernelImage(), typeName, policy);
    }

    /**
     * Creates a scoped struct-layout query using the supplied verification policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param policy verification policy
     * @return structure layout query
     */
    static StructLayout structLayout(FactScope scope, String typeName, VerificationPolicy policy) {
        return new StructLayout(scope, typeName, policy);
    }

    /**
     * Creates a kernel-image enum-member query with the default verification policy.
     *
     * @param typeName type name
     * @param memberName member name
     * @return enumeration value query
     */
    static EnumValue enumValue(String typeName, String memberName) {
        return enumValue(FactScope.kernelImage(), typeName, memberName, defaults());
    }

    /**
     * Creates a kernel-image enum-member query using the supplied verification policy.
     *
     * @param typeName type name
     * @param memberName member name
     * @param policy verification policy
     * @return enumeration value query
     */
    static EnumValue enumValue(String typeName, String memberName, VerificationPolicy policy) {
        return enumValue(FactScope.kernelImage(), typeName, memberName, policy);
    }

    /**
     * Creates a scoped enum-member query using the supplied verification policy.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param memberName member name
     * @param policy verification policy
     * @return enumeration value query
     */
    static EnumValue enumValue(
            FactScope scope, String typeName, String memberName, VerificationPolicy policy) {
        return new EnumValue(scope, typeName, memberName, policy);
    }

    /**
     * Creates a kernel-image symbol query for the requested address space with any symbol category
     * and the default policy.
     *
     * @param symbolName symbol name
     * @param addressSpace address space
     * @return symbol lookup query
     */
    static SymbolLookup symbol(String symbolName, AddressSpace addressSpace) {
        return symbol(
                FactScope.kernelImage(), symbolName, addressSpace, SymbolFilter.any(), defaults());
    }

    /**
     * Creates a kernel-image symbol query for the requested address space and policy, accepting any
     * symbol category.
     *
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param policy verification policy
     * @return symbol lookup query
     */
    static SymbolLookup symbol(
            String symbolName, AddressSpace addressSpace, VerificationPolicy policy) {
        return symbol(
                FactScope.kernelImage(), symbolName, addressSpace, SymbolFilter.any(), policy);
    }

    /**
     * Creates a kernel-image symbol query constrained by address space, symbol filter, and
     * verification policy.
     *
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param filter symbol filter
     * @param policy verification policy
     * @return symbol lookup query
     */
    static SymbolLookup symbol(
            String symbolName,
            AddressSpace addressSpace,
            SymbolFilter filter,
            VerificationPolicy policy) {
        return symbol(FactScope.kernelImage(), symbolName, addressSpace, filter, policy);
    }

    /**
     * Creates a scoped symbol query for the requested address space with any category and the
     * default policy.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param addressSpace address space
     * @return symbol lookup query
     */
    static SymbolLookup symbol(FactScope scope, String symbolName, AddressSpace addressSpace) {
        return symbol(scope, symbolName, addressSpace, SymbolFilter.any(), defaults());
    }

    /**
     * Creates a scoped symbol query for the requested address space and policy, accepting any
     * category.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param policy verification policy
     * @return symbol lookup query
     */
    static SymbolLookup symbol(
            FactScope scope,
            String symbolName,
            AddressSpace addressSpace,
            VerificationPolicy policy) {
        return symbol(scope, symbolName, addressSpace, SymbolFilter.any(), policy);
    }

    /**
     * Creates a scoped symbol query constrained by address space, symbol filter, and verification
     * policy.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param filter symbol filter
     * @param policy verification policy
     * @return symbol lookup query
     */
    static SymbolLookup symbol(
            FactScope scope,
            String symbolName,
            AddressSpace addressSpace,
            SymbolFilter filter,
            VerificationPolicy policy) {
        return new SymbolLookup(scope, symbolName, addressSpace, filter, policy);
    }

    /**
     * Creates a module-scoped, section-relative symbol query restricted to a section and filtered
     * by symbol category.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param sectionName section name
     * @param filter symbol filter
     * @param policy verification policy
     * @return symbol lookup query
     */
    static SymbolLookup sectionSymbol(
            FactScope.KernelModule scope,
            String symbolName,
            String sectionName,
            SymbolFilter filter,
            VerificationPolicy policy) {
        return new SymbolLookup(
                scope,
                symbolName,
                AddressSpace.SECTION_RELATIVE,
                java.util.Optional.of(sectionName),
                filter,
                policy);
    }

    /**
     * Creates a kernel-image query for the nearest symbol in the requested direction from a target
     * address.
     *
     * @param target target address
     * @param addressSpace address space
     * @param direction neighbor direction
     * @return neighboring symbol query
     */
    static SymbolNeighbor symbolNeighbor(
            UInt64 target, AddressSpace addressSpace, SymbolNeighborDirection direction) {
        return new SymbolNeighbor(
                FactScope.kernelImage(),
                target,
                addressSpace,
                direction,
                SymbolFilter.any(),
                defaults());
    }

    /**
     * Creates a kernel-image query for an initialized object with the default verification policy.
     *
     * @param symbolName symbol name
     * @param typeName type name
     * @return initialized object query
     */
    static InitializedObject initializedObject(String symbolName, String typeName) {
        return initializedObject(FactScope.kernelImage(), symbolName, typeName, defaults());
    }

    /**
     * Creates a kernel-image initialized-object query using the supplied verification policy.
     *
     * @param symbolName symbol name
     * @param typeName type name
     * @param policy verification policy
     * @return initialized object query
     */
    static InitializedObject initializedObject(
            String symbolName, String typeName, VerificationPolicy policy) {
        return initializedObject(FactScope.kernelImage(), symbolName, typeName, policy);
    }

    /**
     * Creates a scoped initialized-object query using the supplied verification policy.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param typeName type name
     * @param policy verification policy
     * @return initialized object query
     */
    static InitializedObject initializedObject(
            FactScope scope, String symbolName, String typeName, VerificationPolicy policy) {
        return new InitializedObject(scope, symbolName, typeName, policy);
    }

    /**
     * Creates a kernel-image query for a node at the given path in a device-tree view.
     *
     * @param view device tree view
     * @param path device tree path
     * @return device tree node query
     */
    static DeviceTreeNode deviceTreeNode(DeviceTreeView view, String path) {
        return new DeviceTreeNode(FactScope.kernelImage(), view, path);
    }

    /**
     * Creates a kernel-image query for one named property at a device-tree path.
     *
     * @param view device tree view
     * @param path device tree path
     * @param propertyName device tree property name
     * @return device tree property query
     */
    static DeviceTreeProperty deviceTreeProperty(
            DeviceTreeView view, String path, String propertyName) {
        return new DeviceTreeProperty(FactScope.kernelImage(), view, path, propertyName);
    }

    /**
     * Creates a kernel-image query for compatible strings at a device-tree path.
     *
     * @param view device tree view
     * @param path device tree path
     * @return device tree compatibility query
     */
    static DeviceTreeCompatible deviceTreeCompatible(DeviceTreeView view, String path) {
        return new DeviceTreeCompatible(FactScope.kernelImage(), view, path);
    }

    /**
     * Creates a kernel-image query for memory ranges described by the device-tree view.
     *
     * @param view device tree view
     * @return device tree memory query
     */
    static DeviceTreeMemory deviceTreeMemory(DeviceTreeView view) {
        return new DeviceTreeMemory(FactScope.kernelImage(), view);
    }

    /**
     * Creates a kernel-image query for reserved-memory ranges described by the device-tree view.
     *
     * @param view device tree view
     * @return reserved memory query
     */
    static DeviceTreeReservedMemory deviceTreeReservedMemory(DeviceTreeView view) {
        return new DeviceTreeReservedMemory(FactScope.kernelImage(), view);
    }

    /**
     * Creates a kernel-image query for a labeled physical region in the device-tree view.
     *
     * @param view device tree view
     * @param label region label
     * @return physical region query
     */
    static PhysicalRegion physicalRegion(DeviceTreeView view, String label) {
        return new PhysicalRegion(FactScope.kernelImage(), view, label);
    }

    /**
     * Creates a kernel-image query for the kernel physical load address in the device-tree view.
     *
     * @param view device tree view
     * @return kernel physical load query
     */
    static KernelPhysicalLoad kernelPhysicalLoad(DeviceTreeView view) {
        return new KernelPhysicalLoad(FactScope.kernelImage(), view);
    }

    /**
     * Creates a kernel-image query for the kernel physical offset in the device-tree view.
     *
     * @param view device tree view
     * @return kernel physical offset query
     */
    static KernelPhysicalOffset kernelPhysicalOffset(DeviceTreeView view) {
        return new KernelPhysicalOffset(FactScope.kernelImage(), view);
    }

    /**
     * Creates a kernel-image direct-member offset query restricted to the selected providers.
     *
     * @param typeName type name
     * @param memberName member name
     * @param providers selected provider kinds
     * @return member offset query
     */
    static MemberOffset memberOffset(
            String typeName, String memberName, ProviderKind... providers) {
        return new MemberOffset(
                FactScope.kernelImage(),
                typeName,
                List.of(memberName),
                defaults(),
                ProviderSelection.of(providers));
    }

    /**
     * Creates a kernel-image type-size query restricted to the selected providers.
     *
     * @param typeName type name
     * @param providers selected provider kinds
     * @return type size query
     */
    static TypeSize typeSize(String typeName, ProviderKind... providers) {
        return new TypeSize(
                FactScope.kernelImage(), typeName, defaults(), ProviderSelection.of(providers));
    }

    /**
     * Creates a kernel-image struct-layout query restricted to the selected providers.
     *
     * @param typeName type name
     * @param providers selected provider kinds
     * @return structure layout query
     */
    static StructLayout structLayout(String typeName, ProviderKind... providers) {
        return new StructLayout(
                FactScope.kernelImage(), typeName, defaults(), ProviderSelection.of(providers));
    }

    /**
     * Creates a kernel-image enum-member query restricted to the selected providers.
     *
     * @param typeName type name
     * @param memberName member name
     * @param providers selected provider kinds
     * @return enumeration value query
     */
    static EnumValue enumValue(String typeName, String memberName, ProviderKind... providers) {
        return new EnumValue(
                FactScope.kernelImage(),
                typeName,
                memberName,
                defaults(),
                ProviderSelection.of(providers));
    }

    /**
     * Creates a kernel-image symbol query restricted to the selected providers and accepting any
     * symbol category.
     *
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param providers selected provider kinds
     * @return symbol lookup query
     */
    static SymbolLookup symbol(
            String symbolName, AddressSpace addressSpace, ProviderKind... providers) {
        return new SymbolLookup(
                FactScope.kernelImage(),
                symbolName,
                addressSpace,
                java.util.Optional.empty(),
                SymbolFilter.any(),
                defaults(),
                ProviderSelection.of(providers));
    }

    /**
     * Creates a kernel-image initialized-object query restricted to the selected providers.
     *
     * @param symbolName symbol name
     * @param typeName type name
     * @param providers selected provider kinds
     * @return initialized object query
     */
    static InitializedObject initializedObject(
            String symbolName, String typeName, ProviderKind... providers) {
        return new InitializedObject(
                FactScope.kernelImage(),
                symbolName,
                typeName,
                defaults(),
                ProviderSelection.of(providers));
    }

    /** Returns the policy requiring at least one independent evidence family. */
    private static VerificationPolicy defaults() {
        return new VerificationPolicy.RequireIndependentFamilies(1);
    }

    /**
     * Validates and returns an absolute device-tree path with no empty, dot, or parent components.
     */
    private static String requireDeviceTreePath(String path, String field) {
        ModelSupport.requireString(path, field);
        if (!path.startsWith("/")
                || path.length() > 1
                        && (path.endsWith("/")
                                || java.util.Arrays.stream(path.substring(1).split("/", -1))
                                        .anyMatch(
                                                part ->
                                                        part.isEmpty()
                                                                || part.equals(".")
                                                                || part.equals(".."))))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        return path;
    }

    /** Validates and returns a single device-tree name component. */
    private static String requireDeviceTreeName(String name, String field) {
        ModelSupport.requireString(name, field);
        if (name.isEmpty()
                || name.indexOf('/') >= 0
                || name.indexOf('\0') >= 0
                || name.equals(".")
                || name.equals(".."))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        return name;
    }

    /** Requires a kernel-image scope, rejecting other scope kinds as an invalid model value. */
    private static void requireKernelImageScope(FactScope scope) {
        ModelSupport.require(scope, "scope");
        if (!(scope instanceof FactScope.KernelImage))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "scope");
    }

    /** Validates and returns a printable ASCII physical-region label of at most 32 characters. */
    private static String requirePhysicalLabel(String label, String field) {
        ModelSupport.require(label, field);
        if (label.isEmpty() || label.length() > 32)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        for (int index = 0; index < label.length(); index++) {
            char character = label.charAt(index);
            if (character < 0x20 || character > 0x7e)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, field);
        }
        return label;
    }

    /**
     * Returns the artifact scope in which this query is evaluated.
     *
     * @return scope of this query
     */
    FactScope scope();

    /**
     * Returns the provider selection used to evaluate this query.
     *
     * @return provider selection for this query
     */
    ProviderSelection providers();

    /**
     * Returns the runtime class of values produced by this query.
     *
     * @return class of values returned by this query
     */
    Class<T> valueClass();

    /**
     * Returns the fact category represented by this query.
     *
     * @return kind of fact requested by this query
     */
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

    /**
     * Boolean observation of a caller-declared code relation; no candidate means unknown or
     * unavailable.
     *
     * @param scope scope of the fact query
     * @param key code target key
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record CodePredicate(
            FactScope scope,
            String key,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.FlagValue> {
        /**
         * Creates a predicate query from its scope, key, verification policy, and provider
         * selection.
         *
         * @param scope scope of the fact query
         * @param key code target key
         * @param verification verification policy
         */
        public CodePredicate(FactScope scope, String key, VerificationPolicy verification) {
            this(scope, key, verification, ProviderSelection.allApplicable());
        }

        /** Validates the predicate scope, key, verification policy, and provider selection. */
        public CodePredicate {
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(key, "key");
            if (key.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "key");
            ModelSupport.require(verification, "verification");
            ModelSupport.require(providers, "providers");
        }

        /**
         * Identifies predicate results as flag values.
         *
         * @return class of flag values
         */
        @Override
        public Class<FactValue.FlagValue> valueClass() {
            return FactValue.FlagValue.class;
        }
    }

    /**
     * Represents a query for the offset of a member path within a named type.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param memberPath member path from the containing type
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record MemberOffset(
            FactScope scope,
            String typeName,
            List<String> memberPath,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.OffsetValue> {
        /**
         * Creates a member-offset query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param typeName type name
         * @param memberPath member path from the containing type
         * @param verification verification policy
         */
        public MemberOffset(
                FactScope scope,
                String typeName,
                List<String> memberPath,
                VerificationPolicy verification) {
            this(scope, typeName, memberPath, verification, ProviderSelection.allApplicable());
        }

        /**
         * Validates and stores the scope, type name, member path, policy, and provider selection.
         */
        public MemberOffset {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            memberPath = ModelSupport.copyList(memberPath, "memberPath");
            if (memberPath.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
            memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
            ModelSupport.require(verification, "verification");
        }

        /**
         * Identifies member-offset results as offset values.
         *
         * @return class of offset values
         */
        @Override
        public Class<FactValue.OffsetValue> valueClass() {
            return FactValue.OffsetValue.class;
        }
    }

    /**
     * Represents a query for the size of a named type.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record TypeSize(
            FactScope scope,
            String typeName,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.OffsetValue> {
        /**
         * Creates a type-size query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param typeName type name
         * @param verification verification policy
         */
        public TypeSize(FactScope scope, String typeName, VerificationPolicy verification) {
            this(scope, typeName, verification, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, type name, policy, and provider selection. */
        public TypeSize {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        /**
         * Identifies type-size results as offset values.
         *
         * @return class of offset values
         */
        @Override
        public Class<FactValue.OffsetValue> valueClass() {
            return FactValue.OffsetValue.class;
        }
    }

    /**
     * Represents a query for the complete layout of a named type.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record StructLayout(
            FactScope scope,
            String typeName,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.StructLayoutValue> {
        /**
         * Creates a struct-layout query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param typeName type name
         * @param verification verification policy
         */
        public StructLayout(FactScope scope, String typeName, VerificationPolicy verification) {
            this(scope, typeName, verification, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, type name, policy, and provider selection. */
        public StructLayout {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        /**
         * Identifies struct-layout results as layout values.
         *
         * @return class of structure layout values
         */
        @Override
        public Class<FactValue.StructLayoutValue> valueClass() {
            return FactValue.StructLayoutValue.class;
        }
    }

    /**
     * Represents a query for the signed value of a named enum member.
     *
     * @param scope scope of the fact query
     * @param typeName type name
     * @param memberName member name
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record EnumValue(
            FactScope scope,
            String typeName,
            String memberName,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.SignedValue> {
        /**
         * Creates an enum-member query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param typeName type name
         * @param memberName member name
         * @param verification verification policy
         */
        public EnumValue(
                FactScope scope,
                String typeName,
                String memberName,
                VerificationPolicy verification) {
            this(scope, typeName, memberName, verification, ProviderSelection.allApplicable());
        }

        /**
         * Validates and stores the scope, type and member names, policy, and provider selection.
         */
        public EnumValue {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.requireString(memberName, "memberName");
            ModelSupport.require(verification, "verification");
        }

        /**
         * Identifies enum-member results as signed values.
         *
         * @return class of signed values
         */
        @Override
        public Class<FactValue.SignedValue> valueClass() {
            return FactValue.SignedValue.class;
        }
    }

    /**
     * Represents a symbol lookup, optionally scoped to a section, with address-space and category
     * constraints.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param addressSpace address space
     * @param sectionName section name
     * @param filter symbol filter
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record SymbolLookup(
            FactScope scope,
            String symbolName,
            AddressSpace addressSpace,
            java.util.Optional<String> sectionName,
            SymbolFilter filter,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.AddressValue> {
        /**
         * Creates a symbol query with an optional section constraint and default provider
         * selection.
         *
         * @param scope scope of the fact query
         * @param symbolName symbol name
         * @param addressSpace address space
         * @param sectionName section name
         * @param filter symbol filter
         * @param verification verification policy
         */
        public SymbolLookup(
                FactScope scope,
                String symbolName,
                AddressSpace addressSpace,
                java.util.Optional<String> sectionName,
                SymbolFilter filter,
                VerificationPolicy verification) {
            this(
                    scope,
                    symbolName,
                    addressSpace,
                    sectionName,
                    filter,
                    verification,
                    ProviderSelection.allApplicable());
        }

        /**
         * Creates a symbol query without a section constraint using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param symbolName symbol name
         * @param addressSpace address space
         * @param filter symbol filter
         * @param verification verification policy
         */
        public SymbolLookup(
                FactScope scope,
                String symbolName,
                AddressSpace addressSpace,
                SymbolFilter filter,
                VerificationPolicy verification) {
            this(scope, symbolName, addressSpace, java.util.Optional.empty(), filter, verification);
        }

        /**
         * Creates a symbol query with any symbol category and the default provider selection.
         *
         * @param scope scope of the fact query
         * @param symbolName symbol name
         * @param addressSpace address space
         * @param verification verification policy
         */
        public SymbolLookup(
                FactScope scope,
                String symbolName,
                AddressSpace addressSpace,
                VerificationPolicy verification) {
            this(
                    scope,
                    symbolName,
                    addressSpace,
                    java.util.Optional.empty(),
                    SymbolFilter.any(),
                    verification);
        }

        /**
         * Validates and stores the scope, symbol name, address space, optional section, filter,
         * policy, and provider selection.
         */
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
                    || (addressSpace == AddressSpace.SECTION_RELATIVE
                            && !(scope instanceof FactScope.KernelModule)))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "scope");
        }

        /**
         * Identifies symbol lookup results as address values.
         *
         * @return class of address values
         */
        @Override
        public Class<FactValue.AddressValue> valueClass() {
            return FactValue.AddressValue.class;
        }
    }

    /**
     * Represents a query for the closest matching symbol on one side of a target address.
     *
     * @param scope scope of the fact query
     * @param target target address
     * @param addressSpace address space
     * @param direction neighbor direction
     * @param filter symbol filter
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record SymbolNeighbor(
            FactScope scope,
            UInt64 target,
            AddressSpace addressSpace,
            SymbolNeighborDirection direction,
            SymbolFilter filter,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.SymbolNeighborValue> {
        /**
         * Creates a symbol-neighbor query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param target target address
         * @param addressSpace address space
         * @param direction neighbor direction
         * @param filter symbol filter
         * @param verification verification policy
         */
        public SymbolNeighbor(
                FactScope scope,
                UInt64 target,
                AddressSpace addressSpace,
                SymbolNeighborDirection direction,
                SymbolFilter filter,
                VerificationPolicy verification) {
            this(
                    scope,
                    target,
                    addressSpace,
                    direction,
                    filter,
                    verification,
                    ProviderSelection.allApplicable());
        }

        /**
         * Validates and stores the scope, target, address space, direction, filter, policy, and
         * provider selection.
         */
        public SymbolNeighbor {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(target, "target");
            ModelSupport.require(addressSpace, "addressSpace");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
            ModelSupport.require(verification, "verification");
            if (scope instanceof FactScope.KernelModule
                    && addressSpace == AddressSpace.SECTION_RELATIVE)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "addressSpace");
        }

        /**
         * Identifies symbol-neighbor results by their dedicated value type.
         *
         * @return class of symbol neighbor values
         */
        @Override
        public Class<FactValue.SymbolNeighborValue> valueClass() {
            return FactValue.SymbolNeighborValue.class;
        }
    }

    /**
     * Represents a query for an initialized object reached through a named symbol and declared
     * type.
     *
     * @param scope scope of the fact query
     * @param symbolName symbol name
     * @param typeName type name
     * @param verification verification policy
     * @param providers selected provider kinds
     */
    record InitializedObject(
            FactScope scope,
            String symbolName,
            String typeName,
            VerificationPolicy verification,
            ProviderSelection providers)
            implements FactQuery<FactValue.InitializedObjectValue> {
        /**
         * Creates an initialized-object query using the default provider selection.
         *
         * @param scope scope of the fact query
         * @param symbolName symbol name
         * @param typeName type name
         * @param verification verification policy
         */
        public InitializedObject(
                FactScope scope,
                String symbolName,
                String typeName,
                VerificationPolicy verification) {
            this(scope, symbolName, typeName, verification, ProviderSelection.allApplicable());
        }

        /**
         * Validates and stores the scope, symbol and type names, policy, and provider selection.
         */
        public InitializedObject {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(verification, "verification");
        }

        /**
         * Identifies initialized-object results by their dedicated value type.
         *
         * @return class of initialized object values
         */
        @Override
        public Class<FactValue.InitializedObjectValue> valueClass() {
            return FactValue.InitializedObjectValue.class;
        }
    }

    /**
     * Represents a query for a node in a device-tree view.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param path device tree path
     * @param providers selected provider kinds
     */
    record DeviceTreeNode(
            FactScope scope, DeviceTreeView view, String path, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeNodeValue> {
        /**
         * Creates a device-tree node query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         * @param path device tree path
         */
        public DeviceTreeNode(FactScope scope, DeviceTreeView view, String path) {
            this(scope, view, path, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, node path, and provider selection. */
        public DeviceTreeNode {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
        }

        /**
         * Identifies device-tree node results by their dedicated value type.
         *
         * @return class of device tree node values
         */
        @Override
        public Class<FactValue.DeviceTreeNodeValue> valueClass() {
            return FactValue.DeviceTreeNodeValue.class;
        }
    }

    /**
     * Represents a query for one property on a device-tree node.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param path device tree path
     * @param propertyName device tree property name
     * @param providers selected provider kinds
     */
    record DeviceTreeProperty(
            FactScope scope,
            DeviceTreeView view,
            String path,
            String propertyName,
            ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreePropertyValue> {
        /**
         * Creates a device-tree property query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         * @param path device tree path
         * @param propertyName device tree property name
         */
        public DeviceTreeProperty(
                FactScope scope, DeviceTreeView view, String path, String propertyName) {
            this(scope, view, path, propertyName, ProviderSelection.allApplicable());
        }

        /**
         * Validates and stores the scope, view, node path, property name, and provider selection.
         */
        public DeviceTreeProperty {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
            propertyName = requireDeviceTreeName(propertyName, "propertyName");
        }

        /**
         * Identifies device-tree property results by their dedicated value type.
         *
         * @return class of device tree property values
         */
        @Override
        public Class<FactValue.DeviceTreePropertyValue> valueClass() {
            return FactValue.DeviceTreePropertyValue.class;
        }
    }

    /**
     * Represents a query for compatible strings on a device-tree node.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param path device tree path
     * @param providers selected provider kinds
     */
    record DeviceTreeCompatible(
            FactScope scope, DeviceTreeView view, String path, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeCompatibleValue> {
        /**
         * Creates a compatible-string query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         * @param path device tree path
         */
        public DeviceTreeCompatible(FactScope scope, DeviceTreeView view, String path) {
            this(scope, view, path, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, node path, and provider selection. */
        public DeviceTreeCompatible {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
            path = requireDeviceTreePath(path, "path");
        }

        /**
         * Identifies compatible-string results by their dedicated value type.
         *
         * @return class of device tree compatibility values
         */
        @Override
        public Class<FactValue.DeviceTreeCompatibleValue> valueClass() {
            return FactValue.DeviceTreeCompatibleValue.class;
        }
    }

    /**
     * Represents a query for memory ranges from a device-tree view.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param providers selected provider kinds
     */
    record DeviceTreeMemory(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeMemoryValue> {
        /**
         * Creates a device-tree memory query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         */
        public DeviceTreeMemory(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, and provider selection. */
        public DeviceTreeMemory {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
        }

        /**
         * Identifies device-tree memory results by their dedicated value type.
         *
         * @return class of device tree memory values
         */
        @Override
        public Class<FactValue.DeviceTreeMemoryValue> valueClass() {
            return FactValue.DeviceTreeMemoryValue.class;
        }
    }

    /**
     * Represents a query for reserved-memory ranges from a device-tree view.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param providers selected provider kinds
     */
    record DeviceTreeReservedMemory(
            FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.DeviceTreeReservedMemoryValue> {
        /**
         * Creates a reserved-memory query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         */
        public DeviceTreeReservedMemory(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, and provider selection. */
        public DeviceTreeReservedMemory {
            ModelSupport.require(providers, "providers");
            ModelSupport.require(scope, "scope");
            ModelSupport.require(view, "view");
        }

        /**
         * Identifies reserved-memory results by their dedicated value type.
         *
         * @return class of reserved memory values
         */
        @Override
        public Class<FactValue.DeviceTreeReservedMemoryValue> valueClass() {
            return FactValue.DeviceTreeReservedMemoryValue.class;
        }
    }

    /**
     * Represents a query for a labeled physical region in a device-tree view.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param label region label
     * @param providers selected provider kinds
     */
    record PhysicalRegion(
            FactScope scope, DeviceTreeView view, String label, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalRegionValue> {
        /**
         * Creates a physical-region query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         * @param label region label
         */
        public PhysicalRegion(FactScope scope, DeviceTreeView view, String label) {
            this(scope, view, label, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, label, and provider selection. */
        public PhysicalRegion {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
            label = requirePhysicalLabel(label, "label");
        }

        /**
         * Identifies physical-region results by their dedicated value type.
         *
         * @return class of physical region values
         */
        @Override
        public Class<FactValue.PhysicalRegionValue> valueClass() {
            return FactValue.PhysicalRegionValue.class;
        }
    }

    /**
     * Represents a query for the physical load address of the kernel.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param providers selected provider kinds
     */
    record KernelPhysicalLoad(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalAddressValue> {
        /**
         * Creates a kernel physical-load query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         */
        public KernelPhysicalLoad(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, and provider selection. */
        public KernelPhysicalLoad {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
        }

        /**
         * Identifies kernel physical-load results as physical-address values.
         *
         * @return class of physical address values
         */
        @Override
        public Class<FactValue.PhysicalAddressValue> valueClass() {
            return FactValue.PhysicalAddressValue.class;
        }
    }

    /**
     * Represents a query for the kernel physical offset.
     *
     * @param scope scope of the fact query
     * @param view device tree view
     * @param providers selected provider kinds
     */
    record KernelPhysicalOffset(FactScope scope, DeviceTreeView view, ProviderSelection providers)
            implements FactQuery<FactValue.PhysicalAddressValue> {
        /**
         * Creates a kernel physical-offset query in the kernel-image scope.
         *
         * @param scope scope of the fact query
         * @param view device tree view
         */
        public KernelPhysicalOffset(FactScope scope, DeviceTreeView view) {
            this(scope, view, ProviderSelection.allApplicable());
        }

        /** Validates and stores the scope, view, and provider selection. */
        public KernelPhysicalOffset {
            ModelSupport.require(providers, "providers");
            requireKernelImageScope(scope);
            ModelSupport.require(view, "view");
        }

        /**
         * Identifies kernel physical-offset results as physical-address values.
         *
         * @return class of physical address values
         */
        @Override
        public Class<FactValue.PhysicalAddressValue> valueClass() {
            return FactValue.PhysicalAddressValue.class;
        }
    }
}
