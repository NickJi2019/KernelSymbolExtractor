# Unreleased notes

Local Code inference now separates usable support from exhaustive coverage. LOAD_RESULT targets are located from lifted semantics; complete local relations can finish when the existing verification policy is satisfied. All/Any retain their binding semantics, and explicit all-return and negative predicates keep their coverage requirements. Candidate witness selections may group a nonempty subset of equal-value witnesses; physical overlap still prevents independent votes. AST/DSL, Java signatures and report fields are unchanged. The SLEIGH cumulative-window limit is also debug-only. This is an unreleased behavior change; Sony original/LSE pi_top_task requests now return usable local evidence with incomplete coverage.

Code semantic work quotas are now debug-only, enabled at provider initialization with `-Dkse.debug.semanticLimits=true`. Production defaults no longer stop at those quotas; cancellation and explicit unsupported semantics remain. Public AST/DSL/Java APIs are unchanged. This supersedes earlier budget-preservation notes below. Disabling quotas does not guarantee completion within available memory; the selected Sony long-path measurements with a1GiB JVM heap ended in heap exhaustion.

A rule runtime reuses pure arithmetic, bitwise, comparison and selection results for identical inputs and PCs, avoiding repeated expression construction. Memory, atomic and system reads are not cached. Existing work budgets and public AST/DSL/API contracts are unchanged.

Positive constant products can participate in conditions when the entire scalar input domain fits the result width without overflow. Exact interval preimages preserve rounding and read identity; unsigned relations between scaled values use bounded monotone propagation. Potentially overflowing products, variable-by-variable multiplication and unsupported signed scaled relations remain unknown. Exceeding the existing condition budget does not prove unsatisfiability. Public AST/DSL/API contracts are unchanged. Opposite proportional unsigned bounds are checked for contradiction before propagation, so an already impossible alternative does not exhaust the movement budget. Passing this check still requires the existing feasibility proof; fresh reads at the same address remain distinct.

Contiguous bit slices can participate in comparisons with other scalars when every constraint on the source read in the current alternative is confined to that same slice. Unary slice constraints are remapped and the range remains [0,2^bits); signed comparisons use the result width. Full-value links, different overlapping slices and cross-boundary constraints remain unknown, while fresh reads at the same address remain distinct. This is internal execution support and adds no public AST node.

SLEIGH indirect calls retain their target value. Proven aligned targets within the mapped image use existing call matching and callee admission; unresolved targets report `code.call_target_unproven` instead of a generic unsupported effect. Public AST/DSL/API contracts are unchanged, and no callback target or return behavior is assumed.

Register liveness now computes the least backward fixed point over observed instructions, allowing unused values in known cycles to leave cached state keys. Unknown successors and implicit call/return/trap/wait boundaries remain conservative; execution states and budgets are unchanged.

Periodic bit constraints are shared locally when integer difference bounds prove two values equal within the current partition. This closes contradictory full-width odd/even equality without merging read identities or raising budgets. Nonzero differences and total execution budgets remain separate limitations.

High-contiguous constant masks can compare with tracked scalars through explicit alignment and unsigned integer difference bounds. Read identities, public AST/DSL/API and budgets are unchanged. Sony long-source coverage remains incomplete.

Range comparisons and zero tests can resolve a constant rotation formed from complementary same-width shifts of the same value. Fixed source slices retain read identities and modular constant arithmetic; direct ranges or complements share the existing condition budgets. Zero rotation preserves the original value. Public AST/DSL/API contracts are unchanged.

Same-width scalar comparisons can now include SELECT on either or both sides. Each selected arm remains tied to its guard and original reads; constant arms share the existing comparison semantics. Unknown guards or arms and exhausted condition budgets remain explicit. Public AST/DSL/API contracts are unchanged.

Comparisons and zero tests of zero-extended boolean results preserve their underlying conditions instead of treating them as independent scalars. Periodic slice searches stop after one full common period without losing the least feasible value across period boundaries. Existing budgets and public AST/DSL/API contracts are unchanged; unresolved cross-variable propagation remains explicit.

Code conditions can resolve the sign of a same-width modular difference between scalar values, including both wrapped and non-wrapped cases. Existing read identities, constraints and budgets are preserved; public AST/DSL/API contracts are unchanged.

Code conditions support exact interval preimages for same-width constant XOR and zero/nonzero tests of discontiguous constant AND masks. Read identities and correlations survive; existing interval/clause limits still apply. Unsupported two-variable bitwise comparisons remain unproved.

The Code runtime reprojects cached visits at a program counter when observed successors prove more registers dead. Full condition dependencies, read aliases and call state survive; execution states and budgets are unchanged. Live recurrences cannot be merged as loop invariants.

Condition combination and read-name canonicalization now use a deterministic structural order, fixing differing loop obligations observed across JVM processes for the same input. Public models and budgets are unchanged.

The Code runtime can decompose zero tests of same-width boolean masks and SELECT results. Unresolved conditions no longer become feasible merely because they share no variables with other constraints. Known contradictions can still prove a path impossible; unknown conditions cannot invent witnesses. Public AST/DSL/API contracts are unchanged.

Unknown conditions can conservatively join across a bounded forward scalar arm: equal register values survive and differing values become UNKNOWN. Arms containing memory, control, observable events or special-state writes such as SP are rejected. This does not select a path or add rule conditions. The local Sony PMR variant can continue through its PI relation without modeling full PMR state.

Internally generated evidence sites and CLI JSON object keys now have stable output order, fixing observed cross-JVM report byte differences. Array semantics, caller-provided ordering in the public Witness constructor, and format revisions are unchanged.

The Code runtime conservatively projects ICC_PMR_EL1 scalar accesses: unrelated reads/writes can continue, but read values remain unknown even after a write. Unknown values no longer bypass read, store or atomic matching because they lack a concrete value width; affected matches retain an unproved result instead of claiming complete absence. Public AST/DSL/API contracts are unchanged. Full PMR architectural state is not modeled.

`RulePattern.CaptureAtomicResult` adds capture of modeled atomic results with the same lexical scope, condition domains and continuation ownership as `CaptureValue`. Java `captureAtomicResult` and its Kotlin DSL form serialize through the shared CLI model. Exclusive-store status is U32; compare-exchange/set/clear results are old values at access width. Existing atomic-attempt behavior is unchanged. Exhaustive sealed-pattern consumers must handle the additional node.

This research branch adds generic `CodeCapture`, `CodeExpression.CapturedValue` and `RulePattern.CaptureValue`, with shared Java/Kotlin construction and CLI serialization. Existing methods and defaults remain; source consumers with exhaustive switches over the sealed expression/pattern hierarchies must handle the new nodes. A capture condition limits the declared event domain and does not prove behavior outside it. See the [rule guide](../guides/code-rules.md). These changes are not published.

The structured Code changes are assigned to [1.0.0 (not yet published)](1.0.0.md).
- Added OnFirstAtomic with Java/Kotlin DSL and CLI support for first-atomic-event dispatch. Unselected continuations close without a match; unknown execution remains unknown. Existing Java call signatures and the empty builtin set are unchanged.
- Added atomic ADD input matching and pre-update value capture through Java/Kotlin DSL, CLI and first-event dispatch. Public expression widths are unchanged; later loads remain fresh and memory-order equivalence is not implied.
- ExecutionCoverage obligations now preserve distinct semantic unknown reasons within each relation domain without changing candidates, completeness, the first reason or public model constructors.

- Add explicit `CodePrivateRegion` / `WithPrivateMemory` conditional domains, Java factories and Kotlin `privateMemory`. Existing requests keep no extra regions. Bounds, overlap, alias invalidation and escape checks preserve unknown obligations; this is not an automatic SCS or exception-return guarantee. CLI request/report descriptors retain the declarations.

- Add finite `CodeMemorySpan` / `WithMemorySeparation` domains and Kotlin `separateMemory`, preserving existing private-domain constructors and JSON shapes. Full-width matching can preserve private slots across declared-disjoint shared writes; shared atomic reads remain fresh and private-address escape remains unknown.

Add access-local memory-separation declarations for read-derived addresses through the shared Java/Kotlin AST and CLI. Exact address/width matches preserve private contents only under an explicit caller premise; stable-span APIs remain unchanged.

Support SLEIGH zero-guarded unsigned division through the neutral evaluator, preserving AArch64 zero-divisor and W/X zero-register behavior. Public rule APIs are unchanged.
