package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** One caller query and its ordered rule matches. An empty match list preserves unsupported work. */
public record CodeRuleDemand(FactQuery<?> query, List<Match> matches) {
    public record Match(CodeRule rule, List<FactQuery<?>> lookups) {}

    /** Select once per request. Verification stays on each caller even when its rule is shared. */
    public static List<CodeRuleDemand> select(AnalysisRequest request, CodeRuleSet rules) {
        var demands = new ArrayList<CodeRuleDemand>();
        var byRule = new IdentityHashMap<CodeRule, Match>();
        for (var query : request.queries()) {
            List<Match> matches = List.of();
            if (query.providers().allows(ProviderKind.ARM64_DISASSEMBLY)) {
                for (var rule : rules.rules()) {
                    if (!query.matchesCodeTarget(rule.target())) continue;
                    if (matches.isEmpty()) matches = new ArrayList<>();
                    matches.add(byRule.computeIfAbsent(rule, r -> new Match(r, required(r))));
                }
            }
            // A predicate schedules the phase even if its provider filter suppresses the observation.
            if (!matches.isEmpty() || query instanceof FactQuery.CodePredicate
                    || query.providers().kinds().equals(Set.of(ProviderKind.ARM64_DISASSEMBLY)))
                demands.add(new CodeRuleDemand(query, List.copyOf(matches)));
        }
        return List.copyOf(demands);
    }

    /** The planner resolves canonical facts and keeps the consuming query on each edge. */
    public void contribute(BiConsumer<FactQuery<?>, FactQuery<?>> add) {
        for (var match : matches)
            for (var lookup : match.lookups()) add.accept(query, lookup);
    }

    /** Creates a symbol lookup in text-relative address space using the symbol provider. */
    private static FactQuery.SymbolLookup symbol(String name) {
        return FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL);
    }

    /** Creates a static-virtual lookup for the kernel text base symbol. */
    private static FactQuery.SymbolLookup staticText() {
        return FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL);
    }

    /**
     * Visits each pattern leaf that contributes dependencies, skipping offset-difference
     * constraints.
     */
    private static void leaves(RulePattern pattern, Consumer<RulePattern> visit) {
        if (pattern instanceof RulePattern.WithAccessSeparation separation) {
            visit.accept(separation);
            leaves(separation.child(), visit);
        } else if (pattern instanceof RulePattern.WithMemorySeparation separation) {
            visit.accept(separation);
            leaves(separation.child(), visit);
        } else if (pattern instanceof RulePattern.WithPrivateMemory memory) {
            leaves(memory.child(), visit);
        } else if (pattern instanceof RulePattern.OnFirstAtomic select) {
            leaves(select.child(), visit);
        } else if (pattern instanceof RulePattern.CaptureAtomicResult capture) {
            visit.accept(capture);
            leaves(capture.child(), visit);
        } else if (pattern instanceof RulePattern.CaptureValue capture) {
            visit.accept(capture);
            leaves(capture.child(), visit);
        } else if (pattern instanceof RulePattern.Guarded guarded)
            leaves(guarded.child(), visit);
        else if (pattern instanceof RulePattern.All all)
            all.children().forEach(p -> leaves(p, visit));
        else if (pattern instanceof RulePattern.Any any)
            any.children().forEach(p -> leaves(p, visit));
        else if (!(pattern instanceof RulePattern.DifferentOffsets)) visit.accept(pattern);
    }

    /**
     * Collects the symbol queries needed to evaluate a rule's scopes, callees, and global-address
     * roots.
     */
    private static List<FactQuery<?>> required(CodeRule rule) {
        Set<FactQuery<?>> result = new LinkedHashSet<>();
        leaves(
                rule.pattern(),
                leaf -> {
                    if (leaf instanceof RulePattern.WithAccessSeparation separation) {
                        for (var access : separation.accesses())
                            for (CodeRoot declared : CodeExpression.roots(access.address())) {
                                while (declared instanceof CodeRoot.PointerLoad pointer) declared = pointer.parent();
                                if (declared instanceof CodeRoot.GlobalAddress global) {
                                    result.add(symbol(global.symbol())); result.add(staticText());
                                }
                            }
                        return;
                    }
                    if (leaf instanceof RulePattern.WithMemorySeparation separation) {
                        for (var span : separation.spans()) if (span.root() instanceof CodeRoot.GlobalAddress global) {
                            result.add(symbol(global.symbol()));
                            result.add(staticText());
                        }
                        return;
                    }
                    CodeScope scope;
                    CodeRoot root;
                    List<CodeExpression> expressions = new ArrayList<>();
                    if (leaf instanceof RulePattern.Returns r) {
                        scope = r.scope();
                        root = r.root();
                        r.cases().forEach(c -> expressions.add(c.expression()));
                    } else if (leaf instanceof RulePattern.CallArgument c) {
                        scope = c.scope();
                        root = c.root();
                        expressions.add(c.expression());
                        result.add(symbol(c.callee()));
                    } else if (leaf instanceof RulePattern.CallArguments c) {
                        scope = c.scope();
                        root = null;
                        result.add(symbol(c.callee()));
                        c.inputs().forEach(input -> expressions.add(input.expression()));
                    } else if (leaf instanceof RulePattern.Exists e) {
                        scope = e.scope();
                        root = null;
                    } else if (leaf instanceof RulePattern.AtomicAccess atomic) {
                        scope = atomic.scope();
                        root = null;
                        expressions.add(atomic.address());
                        expressions.addAll(atomic.operands());
                    } else if (leaf instanceof RulePattern.Store store) {
                        scope = store.scope();
                        root = null;
                        expressions.add(store.address());
                        expressions.add(store.value());
                    } else if (leaf instanceof RulePattern.CompareAt compare) {
                        scope = compare.scope();
                        root = null;
                        expressions.add(compare.condition().left());
                        expressions.add(compare.condition().right());
                    } else if (leaf instanceof RulePattern.CaptureAtomicResult capture) {
                        scope = capture.access().scope(); root = null;
                        expressions.add(capture.access().address());
                        expressions.addAll(capture.access().operands());
                        expressions.add(capture.condition().left()); expressions.add(capture.condition().right());
                    } else if (leaf instanceof RulePattern.CaptureValue capture) {
                        scope = capture.scope(); root = null;
                        expressions.add(capture.expected());
                        expressions.add(capture.condition().left()); expressions.add(capture.condition().right());
                    } else {
                        var at = (RulePattern.ValueAt) leaf;
                        scope = at.scope();
                        root = at.root();
                        expressions.add(at.expression());
                    }
                    result.add(symbol(scope.function()));
                    scope.callees().forEach(name -> result.add(symbol(name)));
                    Set<CodeRoot> roots = new LinkedHashSet<>();
                    if (root != null)
                        roots.add(root);
                    expressions.forEach(e -> roots.addAll(CodeExpression.roots(e)));
                    for (CodeRoot declared : roots) {
                        root = declared;
                        while (root instanceof CodeRoot.PointerLoad pointer)
                            root = pointer.parent();
                        if (root instanceof CodeRoot.GlobalAddress global) {
                            result.add(symbol(global.symbol()));
                            result.add(staticText());
                        }
                    }
                });
        return List.copyOf(result);
    }

}
