# Unreleased changes

**English** · [简体中文](unreleased_ZH.md)

[Documentation home](../README.md) · [Rule guide](../guides/code-rules.md) · [Rule contract](../reference/code-rules.md)

These changes are not in Maven 1.0.0 or its CLI release packages. No new version or publication is announced.

## Code rule capabilities

- Explicit root/address expressions and nested reads; signed/unsigned conditions and conditional values.
- Same-event stores, comparisons and multiple call arguments, with conditional entry guards.
- Lexical value capture and same-state continuation; atomic-attempt input matching, result capture and first-event dispatch.
- Caller-declared private intervals, finite separation spans and exact access-separation patterns.
- Java factories, Kotlin DSL and CLI nodes for the same model. `CodeRules.builtin()` remains empty; examples stay caller-owned.

SLEIGH interpretation covers the associated scalar, selected atomic and system-register effects. Widths, fresh reads, admitted calls and conditional domains remain explicit; this is not a general lock-success or kernel-support claim. See the [contract and failure boundaries](../reference/code-rules.md).

## Compatibility and migration

Existing Java method signatures and existing serialized node shapes remain. Exhaustive switches or visitors over sealed expression/pattern hierarchies must handle the added nodes. CLI format revisions remain unchanged, but older decoders may reject new tags: update request producers and consumers together and use matching schema resources.

Usability and coverage are now separate for qualified local Code support. A policy-satisfying `VALUE` may be usable with `complete=false`; default `output(query)` can consume it without automatic selection. Explicit all-return relations and negative predicates retain stronger coverage requirements. Known conflicts, failed dependencies, damaged input and unqualified evidence are not promoted. Candidate witness selections may contain a nonempty same-value subset; inspect the observation for all witnesses.

Production semantic work quotas are disabled by default. Optional `kse.debug.semanticLimits` diagnostics retain cancellation and unsupported outcomes; disabling quotas does not guarantee completion in available memory.

To keep accepting only fully covered results, check `result.usable() && result.complete()`. See the [result decision table](../guides/reading-results.md).
