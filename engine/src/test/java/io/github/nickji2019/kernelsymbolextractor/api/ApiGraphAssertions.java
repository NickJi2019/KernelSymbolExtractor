/*
 * Provides reflection helpers for checking the public API type graph.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** Checks reachable API types for forbidden ordinal members. */
final class ApiGraphAssertions {
    private static final String API_PREFIX = "io.github.nickji2019.kernelsymbolextractor.api.";

    /** Prevents construction of this assertion utility. */
    private ApiGraphAssertions() {}

    /** Traverses API roots and asserts that no forbidden ordinal members are exposed. */
    static void assertNoOrdinalMembers(Set<Class<?>> roots, Set<Class<?>> exceptions) {
        Set<Class<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Class<?>> pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            Class<?> type = pending.removeFirst();
            if (!visited.add(type) || exceptions.contains(type)) continue;
            for (var field : type.getDeclaredFields()) assertNoOrdinalName(type, field.getName());
            var components = type.getRecordComponents();
            if (components != null)
                for (var component : components) assertNoOrdinalName(type, component.getName());
            for (var constructor : type.getConstructors()) {
                for (Type parameter : constructor.getGenericParameterTypes())
                    visit(parameter, pending);
            }
            for (var method : type.getMethods()) {
                if (!(type.isEnum() && method.getName().equals("ordinal")))
                    assertNoOrdinalName(type, method.getName());
                visit(method.getGenericReturnType(), pending);
                for (Type parameter : method.getGenericParameterTypes()) visit(parameter, pending);
            }
            for (Class<?> nested : type.getDeclaredClasses()) pending.addLast(nested);
        }
    }

    /** Asserts that a type does not declare a member with the forbidden ordinal name. */
    private static void assertNoOrdinalName(Class<?> owner, String name) {
        String normalized = name.toLowerCase(java.util.Locale.ROOT);
        assertFalse(normalized.contains("ordinal"), owner.getName() + "." + name);
        assertFalse(normalized.endsWith("ref"), owner.getName() + "." + name);
    }

    /** Adds classes referenced by a type to the pending traversal queue. */
    private static void visit(Type type, ArrayDeque<Class<?>> pending) {
        if (type instanceof Class<?> klass) {
            if (klass.isArray()) visit(klass.getComponentType(), pending);
            else if (klass.getName().startsWith(API_PREFIX)) pending.addLast(klass);
        } else if (type instanceof ParameterizedType parameterized) {
            visit(parameterized.getRawType(), pending);
            for (Type argument : parameterized.getActualTypeArguments()) visit(argument, pending);
            if (parameterized.getOwnerType() != null) visit(parameterized.getOwnerType(), pending);
        } else if (type instanceof GenericArrayType array)
            visit(array.getGenericComponentType(), pending);
    }
}
