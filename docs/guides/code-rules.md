# Author structured Code rules

Semantic work quotas are disabled by default. For performance diagnostics, start the JVM with `-Dkse.debug.semanticLimits=true` before the provider is initialized. This enables the existing instruction/state/expression and local solver, binding, stack-slot and depth thresholds; it adds no AST/DSL or Java API parameter. Cancellation and unsupported-semantics reporting remain active. Cache-retention caps and conservative proof lookahead do not stop production execution. References below to budget exhaustion apply to this explicit debug mode; input validation is unchanged.

Positive constant products can participate in conditions when the entire scalar input domain fits the result width without overflow. Exact interval preimages preserve rounding and read identity; unsigned relations between scaled values use bounded monotone propagation. Potentially overflowing products, variable-by-variable multiplication and unsupported signed scaled relations remain unknown. Exceeding the existing condition budget does not prove unsatisfiability. Public AST/DSL/API contracts are unchanged. Opposite proportional unsigned bounds are checked for contradiction before propagation, so an already impossible alternative does not exhaust the movement budget. Passing this check still requires the existing feasibility proof; fresh reads at the same address remain distinct.

Contiguous bit slices can participate in comparisons with other scalars when every constraint on the source read in the current alternative is confined to that same slice. Unary slice constraints are remapped and the range remains [0,2^bits); signed comparisons use the result width. Full-value links, different overlapping slices and cross-boundary constraints remain unknown, while fresh reads at the same address remain distinct. This is internal execution support and adds no public AST node.

**English** · [简体中文](code-rules_ZH.md)

The unreleased extensions add explicit addresses, nested reads, conditional values,
comparison events, and multiple values from one store or call. See the
[Java/Kotlin address examples](../../samples/code-rules/address-relations.md) for
the common AST and conditional domains. Existing Load and return rules below
remain supported.

[Documentation](../README.md) · [API](../reference/api.md) · [Compatibility changes](../release-notes/1.0.0.md)

Using existing rules or diagnosing a result? Start with [the Code provider guide](code-provider.md).

Java factories and the Kotlin DSL build the same immutable rules. Rules belong to the caller. `CodeRules.builtin()` is retained and currently returns an empty set; [samples/code-rules](../../samples/code-rules/README.md) provides Java and CLI examples.

| Sample target | Meaning |
|---|---|
| `task_struct.prio` | Task priority |
| `task_struct.pid` | Task ID |
| `task_struct.tgid` | Thread group ID |

The sample covers these three members. These examples target Android 5.10 ARM64 only, have not been broadly validated, and are temporarily excluded from builtin. Results depend on the image and available symbols. Boolean queries require a caller-defined rule.

`AtomicAccess` observes inputs to the first atomic write attempt; `EXCLUSIVE_LOAD_RESULT`
retains exclusive-read identity. Neither asserts successful modification or lock acquisition.

## Java and Kotlin share one model

Java callers use factories directly, without Kotlin builders:

```java
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;

var prio = offset("prio");
var rule = CodeRules.memberOffset("task_struct", "prio", prio,
        returnsAll(scope("task_prio"), argument(0),
                subtract(load32(prio), u32(100))));
var configured = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule)));
// After adding samples/code-rules/java/example/TaskRules.java to your application:
var sampled = KernelExtractors.withCodeRules(example.TaskRules.create());
```

The Kotlin form produces the same immutable tree:

```kotlin
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors

val rules = codeRules {
    val prio = offset("prio")
    val priority = inFunction("task_prio") {
        val task = argument(0)
        returnsAll(load32(task + prio) - u32(100))
    }
    memberOffset("task_struct", "prio", prio, priority)
}
val configured = KernelExtractors.withCodeRules(rules)
```

See [SleighDslIntegrationTest](../../engine/src/sleighTest/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/decoder/sleigh/SleighDslIntegrationTest.kt) for the complete, compiled PRIO and PID/TGID DSL and its public extraction call. PID/TGID share a guarded return relation: a zero SP_EL0 root returns the 64-bit `-22` value; a nonzero root returns `signExtend64(load32(pid)) OR (zeroExtend64(load32(tgid)) << 32)`. `differentOffsets(pid, tgid)` filters equal bindings. Two member rules project the two outputs from that relation.

| Authoring form | AST semantics |
|---|---|
| `load32(task + prio)` | U32 load with an offset variable; the relation owns the root |
| `returnsAll` | One binding must satisfy every feasible normal return; open coverage yields no return witness |
| `allOf` | Natural join on equal variable bindings |
| `anyOf` | Union; an unknown alternative keeps coverage incomplete |
| `differentOffsets` | A bound-variable filter, never a source of bindings |
| `memberOffset` | Target declaration plus the variable to project |

`inFunction` returns a relation; `memberOffset` or `codePredicate` registers a rule. Each function block must declare exactly one terminal relation. Builders close on normal and exceptional exits, captured expressions cannot cross function scopes, and the resulting rule set is deeply immutable. Construction performs validation without input I/O. Field names are the rule author's semantic declarations; they do not select specialized algorithms.

## Boolean observations

Predicate keys belong to the caller and never select a special algorithm. This example observes an actual SP_EL0 read on a feasible path; it defines an explicit caller rule:

```java
var relation = exists(scope("remove_waiter"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
var rule = CodeRules.codePredicate("remove_waiter.reads_sp_el0", relation);
var query = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
var report = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule))).extract(sources, query);
var result = report.result(query);
if (result.usable()) {
    boolean observed = result.candidates().get(0).value().value();
}
```

Kotlin builds the same AST:

```kotlin
val rules = codeRules {
    val relation = inFunction("remove_waiter") { exists(systemRegisterRead(SP_EL0)) }
    codePredicate("remove_waiter.reads_sp_el0", where = relation)
}
```

`Exists` examines validated neutral instruction inputs, not an assembly string or an initialized root. True has feasible-path witnesses; false requires a nonempty, closed domain and full absence support. Missing or conflicting symbols, truncated inputs, unknown instructions and exhausted budgets do not become false. A proven stable finite-state cycle may close the event search; growing state remains bounded and unknown. Only explicitly admitted callees are expanded.

An event relation can record cycle coverage with a `StateInvariant` obligation when the same program point has equivalent live values, read aliases, stack, call frames, exclusive monitor, local event state and all related path conditions. An old constraint component may be omitted only when it is disconnected from live state, query roots and unsupported constraints, and was covered by the feasible-path check. Indirect correlations and return-case conditions on overwritten arguments remain observable. Event-domain coverage does not prove termination. A pruning key that drops conditions, or a growing address, does not establish this invariant. Member `Returns` keeps its existing return-coverage requirement. `EvaluationStop` separately records resource or failure stops even when the top-level reason already identifies an earlier unknown; consumers should inspect the full obligation list.

Code rules in one call share fixed resource budgets. Evaluation rotates between rule/image pairs on the calling thread, including relation joins; observations retain request/rule/image order. Short sources can finish while complex sources remain pending. A finite budget does not guarantee completion for every source or identical incomplete candidates after request reordering. A successful isolated request does not establish coverage for the combined request.

Actual execution of an admitted callee preserves its computed register values, flags and path correlations on return; it does not apply a second ABI clobber or restore the caller’s old volatile values. Unknown callees and unproved return-address memory remain unknown. Conditions can combine full-value comparisons with contiguous bit slices produced by truncation, zero extension, shifts and masks. Slice constraints retain the original captured value; they are not independent booleans. Unsupported sparse masks or exhausted bounded propagation remain unknown.

Indirect calls retain their actual target value. A proven aligned constant target inside the mapped image uses the same argument matching and callee admission as a direct call. Unresolved targets report `code.call_target_unproven`; the engine does not guess callbacks from symbol names or assume their return behavior.

Predicates may also wrap Returns, CallArgument, ValueAt, All and Any. Joins/unions contain positive tuples; false is projected only from a closed final empty relation. True witnesses can retain offset bindings while the result is a `FlagValue`. A constant-return predicate can use `returnsAll(argument(0), u32(0))` and still needs an actual feasible normal return to be true.

Predicate witnesses carry `predicateValue()` and have no projected `byteOffset()`. False witnesses cover the entire inspected domain. Each candidate selection includes a nonempty group of witnesses for its boolean value; the observation retains all witnesses. Opposing rules with the same key remain a conflict; missing evidence is not false. A predicate is a code observation, not a product or patch-status verdict.

## Capture an actual value and continue

`CaptureValue` binds the first actual matching event, solves its offsets, restricts the captured value with a `CodeCondition`, and continues the same execution state after the remaining effects of that instruction.

```java
var d = offset("real_cred");
var credential = capture("credential", ScalarWidth.U64);
var s = scope("get_task_cred");
var relation = captureValue(s, credential, RulePattern.UseKind.LOAD_RESULT,
    read64(addressOf(argument(0), d)),
    compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(credential), bits64(0)),
    valueAt(s, argument(0), RulePattern.UseKind.LOAD_RESULT,
        read32(capturedValue(credential))));
```

Conditions may use bound captures, entry roots, constants and already solved offsets; they cannot read memory. Free references, duplicate names, width mismatches and cross-scope children are rejected when constructing the complete rule. Children are same-scope leaves or nested captures/guards, not independent `All`/`Any` evaluations.

`ConditionDomain` records a feasible admitted domain; `ConditionDomainExcluded` records behavior outside the declared condition. An empty or unknown domain cannot prove absence. Later reads at the same address remain fresh. Unknown prefixes, traps, waits and shared resource limits still apply. This conditional usage example does not close the original unconditional trap path. [Kotlin example](../../samples/code-rules/address-relations.md#实际值捕获与条件域).

`CaptureAtomicResult(capture, access, condition, child)` reuses `AtomicAccess` to match the first atomic attempt's kind, address and inputs, then captures its modeled result. An exclusive store produces a U32 status even for U64 data; CAS/SET/CLEAR produce the old value at the access width. This distinction follows [STXR](https://www.scs.stanford.edu/~zyedidia/arm64/stxr.html) and [CAS](https://www.scs.stanford.edu/~zyedidia/arm64/cas.html) semantics. A kind/input mismatch ends that prefix. Unknown exclusive-monitor state cannot be repaired by declaring a zero-status condition. Both status branches remain available unless explicitly excluded by the declared condition, and later loads remain fresh. Existing `AtomicAccess` still observes attempts without asserting success.

## Cross-check callers

Register separate ordinary rules for the same target. `callArgument(scope("caller", "task_prio"), argument(0), "sink", 0, expression)` observes the first target call's argument, allowing explicit expansion of `task_prio`. `valueAt(scope("inline"), argument(1), RulePattern.UseKind.SUBTRACT_RESULT, expression)` observes a local subtraction without requiring a later return. [CodeRuleDslTest](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/api/code/dsl/CodeRuleDslTest.kt) compares complete Java and Kotlin multi-caller trees.

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

Caller names, labels and rule counts do not add votes. Reusing the same helper's binding instruction supplies one physical group; a separate inline binding site can supply another. Unproven separation is grouped conservatively. Different offsets remain `CONFLICT`, without majority selection. The caller remains responsible for supplying sources from the same kernel.

## Evidence and ownership

Check `result.usable()` before consuming the value. Qualified local Code support can satisfy the requested policy with `complete=false`, provided dependencies are available and no known conflict exists. Default `output(query)` can use this inference without enabling automatic selection. Coverage remains incomplete. `ValueAt(LOAD_RESULT)` searches width/data-dependency leads, then the existing interpreter checks actual roots, conditions, memory and admitted calls. Sufficient support ends further alternatives and releases pending state. Other declared sources retain their attempts. Static shapes alone are not evidence; unsearched sources do not establish absence. Explicit `Returns`, negative predicates and All bindings retain their stronger semantics. Backend or contract failure clears the affected relation's candidates and records FAILED. Unsupported rules, absent input, unknown effects, unavailable adapters and conflicting symbols retain distinct outcomes.

Local scalar analysis can retain recognized system-register effects whose values are not modeled. Currently this projection covers only the exact ICC_PMR_EL1 read/write encodings: reads stay unknown, including after a write. Unrelated accesses can continue; an address, branch or match that still depends on an unknown value remains unproved. The domain assumes legal local instruction execution; it does not prove access permissions, exception recovery, physical/virtual routing, interrupt masking or waiting progress. Other system control registers do not automatically receive this treatment.

An unknown condition can join across a restricted forward straight-line arm. Equal register values survive; different values become UNKNOWN rather than selecting one side or inventing a selectable symbol. The arm is limited to 32 instructions containing register copies/extensions or supported opaque system scalar accesses. Memory accesses, calls, traps, nested control flow, SP writes and observable events prevent this join. Only subsequent relations independent of the discarded differences can close. Evidence-site sets include both inspected sides, not a single dynamic execution trace.

For each Code `CandidateEvidence`, unwrap the observation, proof and selection, then inspect that evidence item's nonempty group of equal-value witnesses:

```java
var observation = evidence.codeRule().orElseThrow();
var proof = observation.semanticProof().orElseThrow();
var indexes = evidence.codeSelection().orElseThrow().witnessIndexes();
```

Separate groups can form separate evidence items. Repeated execution and overlapping physical binding sites do not add independent votes. Each witness exposes per-variable `offsetBindingSites()`; observation `instructions()` and `mapping()` explain their coordinates. Attempts retain coverage and symbol dependencies. Pure merge preserves these references and cannot promote incomplete Code coverage to complete.

`configured.extract(...)` owns preparation and closure. `configured.analyzer().analyzePrepared(request, resources)` uses the existing terminal `ExtractionOutcome`, borrows the resources and leaves their owner with the caller. Decoders close before the borrow ends. Default extraction and the no-argument analyzer have an empty rule set.

## Validate this branch

Synthetic tests cover the specified instruction sequences. Three BTI/PAC/AUT encodings check only the pinned SLEIGH language’s zero-effect output. They do not establish return authentication or complete architectural semantics. Runtime patches and hidden control flow in real images require separate validation.

```sh
./gradlew :engine:test --tests '*Code*Test' :engine:sleighTest :engine:packagedSleighTest
```

The engine compiles the checked-in Java SLEIGH sources directly as Java 17 and packages the original validated SLA. No upstream checkout or runtime shrinking step is needed. See [build instructions](../../CONTRIBUTING.md) and [source provenance](../../engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/README.md). Consumers need Java 17+ or Android API 31+.

The decoder reads the bounded SLA resource from memory and verifies its fixed digest. Each open owns a Java runtime, per-window context and bounded identity ledger; close releases these references before resource borrows end. No library extraction, temporary files or `System.load` occurs in production. Ghidra-derived runtime sources use a private KSE namespace and depend only on the JDK.

Android requires API 31+. Set SDK 37 and `ANDROID_HOME`, then run `:android:assembleRelease`. The AAR includes consumer keep rules and depends on the same-version Java engine. Production execution uses no NDK, ABI filter or `System.loadLibrary`. Default entry points still use an empty rule set.

Use standard Maven publication and test tasks for independent consumers; see the [maintainer guide](../../CONTRIBUTING.md#local-maven-artifacts-and-independent-consumers). Run AGP’s `connectedReleaseAndroidTest` on a maintainer-prepared device; Gradle no longer creates or manages AVDs. The library supplies service keep rules; the sample retains its smoke entry and required test-framework names. Existing platform results remain in the [master plan](../plan/MASTER-PLAN.md); removed custom verification tasks are historical references only.

These gates establish synthetic-vector behavior, loading and lifecycle, not real kernel or physical-device support.
## Select an atomic instruction variant

`OnFirstAtomic(event, child)` selects the first modeled atomic event on the current path: `EXCLUSIVE_LOAD`, `EXCLUSIVE_STORE`, `COMPARE_EXCHANGE`, `SET`, `CLEAR`, or `ADD`. A matching kind continues the child at the same operation with the same state. A known different kind closes that prefix without a match; it never searches ahead. The child still proves addresses, operands and conditions. Selection alone does not prove lock acquisition.

Java uses `CodePatterns.onFirstAtomic(event, child)`; Kotlin uses `onFirstAtomic(event) { ... }` inside a function rule. Wrap an LL/SC capture chain with EXCLUSIVE_LOAD and a CAS chain with COMPARE_EXCHANGE, then combine with Any. A selector can follow earlier captures and retains their identities. Its child remains a single continuation chain in the same scope.

An unselected child has no capture-domain obligations. Once selected, an unproved condition domain remains unknown. Unknown calls, waits, traps and resource stops before selection remain unknown. AtomicDispatch and AtomicDispatchExcluded record selection; instruction records retain byte support. An excluded continuation ends the prefix, while a selected continuation executes the full instruction effects. Variants of the same host are not independent sources.
`AtomicKind.ADD` matches an address and one delta operand. Represent a negative delta as an access-width bitvector, for example `u32(0xffffffffL)` for decrementing by one. `CaptureAtomicResult` captures the pre-update value, not the sum; later loads remain fresh. `AtomicEvent.ADD` participates in first-event dispatch. Java and Kotlin reuse atomicAccess/captureAtomicResult; public expressions remain U32/U64. STADD discards its result without writing SP; Rn=31 denotes the SP address. Scalar value/address support does not assert equivalent synchronization across acquire/release forms.
A relation can have a SATISFIED witness while domainClosed is false. ExecutionCoverage obligations retain each distinct semantic unknown encountered in that relation domain, deduplicating repeated reasons. EvaluationStop still records resource/failure stops. The top-level reason remains the first reason; it is not an exhaustive list of blockers. byteOffset remains the extracted value, not a failing instruction address.

### Explicit private-memory domains

`CodePatterns.withPrivateMemory(List.of(privateRegion(18, 0, 16)), relation)`
selects a conditional execution domain: a valid, invocation-owned 16-byte region
at the entry value of general register 18. It does not infer shadow-stack ownership
from an instruction sequence or configuration. Kotlin builds the same AST:

```kotlin
inFunction("task_prio", callees = listOf("helper")) {
    privateMemory(entryRegister = 18, byteOffset = 0, byteSize = 16)
    returnsAll(argument(0), load32(argument(0) + offset))
}
```

Declare regions outside capture continuations. Their lifetime covers the root
invocation and interpreted callees; regions and the ordinary stack are disjoint,
with no asynchronous modifications. No initial contents are assumed. Exact-root,
in-bounds ordinary stores may feed later loads. Partial overlap removes the old
slot; potential aliases invalidate private contents. Other pointers are not
silently classified as disjoint. Escape, bounds failures, unsupported private
atomics, unexplained calls and exceptions retain named unknown obligations.

The observation retains `WithPrivateMemory` and its declarations in the original
rule AST. `code.declared_region_access_checked` records a checked access within
that domain; it does not prove the caller's ownership assumption. Keep the
unconditional rule separate when its completeness also matters. Existing requests
have no additional private regions by default.

Unreduced numeric conditions involving a region address currently remain
`code.private_memory_condition_unproven`: the solver does not yet combine
address arithmetic with the declared separation and validity assumptions.
Conditions on ordinary loaded data remain supported.

### Finite separation from private memory

`withMemorySeparation(List.of(memorySpan(argument(0), 0, 8)), privateRelation)`
selects an ordinary byte span disjoint from every private interval in its child
`WithPrivateMemory` domain. It does not give the ordinary span private ownership,
initial contents, or stable values. Kotlin uses the same nodes:

```kotlin
inFunction("task_prio", callees = listOf("helper")) {
    privateMemory(entryRegister = 18, byteOffset = 0, byteSize = 16)
    separateMemory(argument(0), byteOffset = 0, byteSize = 8)
    returnsAll(argument(0), load32(argument(0) + offset))
}
```

A span must cover the entire actual access width. A one-byte-short range, a partial
overlap or a different root cannot preserve private slots. Entry arguments,
entry system registers and mapped globals are supported; read-defined PointerLoad
roots are not stable entry declarations. Shared reads after atomic writes remain
fresh. Address escape through ordinary stores or atomic updates remains unknown.
The report retains the premise and records `code.declared_separation_applied`
when used; this is a conditional effect check, not inferred alias evidence.


### Access-local memory separation

Stable `CodeMemorySpan` declarations are unchanged. `CodeMemoryAccess(address, byteSize)` describes actual accesses matching an explicit address expression and an exact byte width. Wrap a private domain with `CodePatterns.withAccessSeparation(accesses, child)`; Kotlin offers `separateAccess(address, byteSize)` in the function builder. This supports read-derived addresses without assigning a persistent identity to repeated reads.

Address patterns cannot bind offset variables or refer to captures. Every access receives a fresh match context; a different starting address, width, or unknown expression retains may-alias handling. Declarations do not permit private-pointer escapes, summarize unknown calls, or stabilize shared memory/atomic results. Only actual writes using the declaration record `code.declared_access_separation_applied`.

CLI nodes are `code_memory_access` (`address, byteSize`) and `pattern.with_access_separation` (`accesses, child`). The declaration is a caller-owned premise preserved in the rule/report, not inferred NoAlias evidence. Keep reports for original and additionally constrained requests distinct.
