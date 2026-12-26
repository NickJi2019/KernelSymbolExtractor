# Author structured Code rules

**English** · [简体中文](code-rules_ZH.md)

[Documentation](../README.md) · [API](../reference/api.md) · [Compatibility changes](../release-notes/1.0.0.md)

Using existing rules or diagnosing a result? Start with [the Code provider guide](code-provider.md).

Java factories and the Kotlin DSL build the same immutable rules. Rules belong to the caller. `CodeRules.builtin()` is retained and currently returns an empty set; [samples/code-rules](../../samples/code-rules/README.md) provides Java and CLI examples.

| Sample target | Meaning |
|---|---|
| `task_struct.prio` | Task priority |
| `task_struct.pid` | Task ID |
| `task_struct.tgid` | Thread group ID |

The sample covers these three members. These examples target Android 5.10 ARM64 only, have not been broadly validated, and are temporarily excluded from builtin. Results depend on the image and available symbols. Boolean queries require a caller-defined rule.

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

`Exists` examines validated neutral instruction inputs, not an assembly string or an initialized root. True has feasible-path witnesses; false requires a nonempty, closed domain and full absence support. Missing or conflicting symbols, truncation, unknown instructions and exhausted budgets do not become false. A proven stable finite-state cycle may close the event search; growing state remains bounded and unknown. Only explicitly admitted callees are expanded.

Predicates may also wrap Returns, CallArgument, ValueAt, All and Any. Joins/unions contain positive tuples; false is projected only from a closed final empty relation. True witnesses can retain offset bindings while the result is a `FlagValue`. A constant-return predicate can use `returnsAll(argument(0), u32(0))` and still needs an actual feasible normal return to be true.

Predicate witnesses carry `predicateValue()` and have no projected `byteOffset()`. False witnesses cover the entire inspected domain. Candidate selections include all witnesses of their boolean value. Opposing rules with the same key remain a conflict; missing evidence is not false. A predicate is a code observation, not a product or patch-status verdict.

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

Check `result.usable()` before consuming the value. A candidate with `complete=false` retains a valid local witness without claiming exhaustive coverage. Backend or contract failure clears the affected relation's candidates and records FAILED. Unsupported rules, absent input, unknown effects, unavailable adapters and conflicting symbols retain distinct outcomes.

For each Code `CandidateEvidence`, unwrap the observation, proof and selection, then inspect the candidate's complete set of equal-value witnesses:

```java
var observation = evidence.codeRule().orElseThrow();
var proof = observation.semanticProof().orElseThrow();
var indexes = evidence.codeSelection().orElseThrow().witnessIndexes();
```

Each witness exposes per-variable `offsetBindingSites()`; observation `instructions()` and `mapping()` explain their coordinates. Attempts retain coverage and symbol dependencies. Pure merge preserves these references and cannot promote incomplete Code coverage to complete.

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
