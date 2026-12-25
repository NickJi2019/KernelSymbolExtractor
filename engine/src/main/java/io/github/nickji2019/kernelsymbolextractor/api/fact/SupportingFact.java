package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * A query and its result used to explain another fact. Follow {@link #result()}
 * to inspect this dependency even if it was not requested as a top-level query.
 * An incomplete supporting result makes the enclosing result incomplete.
 *
 * @param <T> the supporting query's value type
 * @param query the supporting query
 * @param result the corresponding result, including its own attempts and evidence
 */
public record SupportingFact<T extends FactValue>(FactQuery<T> query, FactResult<T> result) {
    public SupportingFact {
        ModelSupport.require(query, "query");
        ModelSupport.require(result, "result");
        FactGraph.validateQueryResult(query, result);
    }

    static void validateAcyclic(List<SupportingFact<?>> roots) {
        java.util.ArrayList<FactResult<?>> results = new java.util.ArrayList<>();
        for (SupportingFact<?> root : roots) results.add(root.result());
        validateAcyclicResults(results);
    }

    static void validateAcyclicResults(Iterable<? extends FactResult<?>> roots) {
        java.util.ArrayList<FactResult<?>> checkedRoots = new java.util.ArrayList<>();
        for (FactResult<?> root : roots) checkedRoots.add(root);
        validateAcyclicGraph(checkedRoots, result -> {
            java.util.ArrayList<FactResult<?>> children = new java.util.ArrayList<>();
            for (SupportingFact<?> child : result.supportingFacts()) children.add(child.result());
            return children;
        });
    }

    static <T> void validateAcyclicGraph(Iterable<? extends T> roots,
            java.util.function.Function<T, ? extends Iterable<? extends T>> childrenOf) {
        Set<Object> visiting = Collections.newSetFromMap(new IdentityHashMap<>());
        IdentityHashMap<Object, Boolean> genericVisited = new IdentityHashMap<>();
        ArrayDeque<GenericFrame<T>> stack = new ArrayDeque<>();
        for (T result : roots) {
            if (genericVisited.containsKey(result)) continue;
            visiting.add(result);
            stack.push(new GenericFrame<>(result, childrenOf.apply(result).iterator()));
            while (!stack.isEmpty()) {
                GenericFrame<T> frame = stack.peek();
                if (!frame.children.hasNext()) {
                    stack.pop();
                    visiting.remove(frame.node);
                    genericVisited.put(frame.node, Boolean.TRUE);
                    continue;
                }
                T child = frame.children.next();
                if (visiting.contains(child)) throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "supportingFacts");
                if (genericVisited.containsKey(child)) continue;
                visiting.add(child);
                stack.push(new GenericFrame<>(child, childrenOf.apply(child).iterator()));
            }
        }
    }

    private static final class GenericFrame<T> {
        final T node;
        final Iterator<? extends T> children;
        GenericFrame(T node, Iterator<? extends T> children) {
            this.node = node;
            this.children = children;
        }
    }

}
