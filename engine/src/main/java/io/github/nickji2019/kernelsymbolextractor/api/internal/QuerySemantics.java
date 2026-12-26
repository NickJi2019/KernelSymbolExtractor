/*
 * Defines shared semantic comparisons for fact queries and their verification policies.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;

import java.util.List;

/**
 * Internal Linux fact identity; execution selection and verification remain query identity.
 *
 * @hidden
 */
public final class QuerySemantics {
    /** Prevents construction of this stateless query-semantics utility. */
    private QuerySemantics() {}

    /** Compares two fact queries by their semantic identity. */
    public static boolean sameFact(FactQuery<?> left, FactQuery<?> right) {
        return left.getClass() == right.getClass()
                && left.scope().equals(right.scope())
                && identity(left).equals(identity(right));
    }

    /** Builds the identity components used to compare a fact query. */
    private static List<?> identity(FactQuery<?> query) {
        if (query instanceof FactQuery.CodePredicate q) return List.of(q.key());
        if (query instanceof FactQuery.MemberOffset q) return List.of(q.typeName(), q.memberPath());
        if (query instanceof FactQuery.TypeSize q) return List.of(q.typeName());
        if (query instanceof FactQuery.StructLayout q) return List.of(q.typeName());
        if (query instanceof FactQuery.EnumValue q) return List.of(q.typeName(), q.memberName());
        if (query instanceof FactQuery.SymbolLookup q)
            return List.of(q.symbolName(), q.addressSpace(), q.sectionName(), q.filter());
        if (query instanceof FactQuery.SymbolNeighbor q)
            return List.of(q.target(), q.addressSpace(), q.direction(), q.filter());
        if (query instanceof FactQuery.InitializedObject q)
            return List.of(q.symbolName(), q.typeName());
        if (query instanceof FactQuery.DeviceTreeNode q) return List.of(q.view(), q.path());
        if (query instanceof FactQuery.DeviceTreeProperty q)
            return List.of(q.view(), q.path(), q.propertyName());
        if (query instanceof FactQuery.DeviceTreeCompatible q) return List.of(q.view(), q.path());
        if (query instanceof FactQuery.DeviceTreeMemory q) return List.of(q.view());
        if (query instanceof FactQuery.DeviceTreeReservedMemory q) return List.of(q.view());
        if (query instanceof FactQuery.PhysicalRegion q) return List.of(q.view(), q.label());
        if (query instanceof FactQuery.KernelPhysicalLoad q) return List.of(q.view());
        return List.of(((FactQuery.KernelPhysicalOffset) query).view());
    }

    /** Returns the verification policy requested by a fact query. */
    public static VerificationPolicy verification(FactQuery<?> query) {
        if (query instanceof FactQuery.CodePredicate q) return q.verification();
        if (query instanceof FactQuery.MemberOffset q) return q.verification();
        if (query instanceof FactQuery.TypeSize q) return q.verification();
        if (query instanceof FactQuery.StructLayout q) return q.verification();
        if (query instanceof FactQuery.EnumValue q) return q.verification();
        if (query instanceof FactQuery.SymbolLookup q) return q.verification();
        if (query instanceof FactQuery.SymbolNeighbor q) return q.verification();
        if (query instanceof FactQuery.InitializedObject q) return q.verification();
        return null;
    }
}
