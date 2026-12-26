# Author structured Code rules (unreleased)

**English** · [简体中文](code-rules_ZH.md)

[Documentation](../README.md) · [API](../reference/api.md) · [Compatibility changes](../release-notes/unreleased.md)

This page describes the current, unreleased source branch, **not Maven 0.1.0**. The Java AST, Kotlin DSL, evaluator and production Java SLEIGH provider are connected. The ordinary engine JAR embeds the private Java runtime, pinned SLA and sole backend service; the Android AAR reuses that engine through its same-version dependency. No native installation, backend path or ABI-specific library is needed. Invalid SLA identity produces `code.decoder_version_mismatch`; missing/unreadable SLA produces `code.decoder_open_failed`; applicable rules without an Image produce `code.no_input`. There is no fallback.

The built-in set currently contains three ordinary rules: `task_struct.prio`, `pid` and `tgid`. Tests use the existing instruction vectors. Platform execution and packaging are tracked separately in the [current plan](../plan/code-provider-design.md#m4-正式后端装载与平台打包); these vectors do not establish support for arbitrary kernels. Code analysis currently consumes prepared `Arm64Image` resources; ELF Code views remain pending. Existing preparation owns boot/compression parsing and resource lifetime.

Marker vectors only check the fixed SLEIGH language's zero-effect output for three BTI/PAC/AUT encodings. They do not establish return-authentication or complete architectural semantics. Runtime patches, hidden control edges and mechanism coverage in real images require separate validation.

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
// Explicitly select the existing three rules instead:
var builtins = KernelExtractors.withCodeRules(CodeRules.builtin());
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

See [SleighDslIntegrationTest](../../engine/src/sleighTest/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/sleigh/SleighDslIntegrationTest.kt) for the complete, compiled PRIO and PID/TGID DSL and its public extraction call. PID/TGID share a guarded return relation: a zero SP_EL0 root returns the 64-bit `-22` value; a nonzero root returns `signExtend64(load32(pid)) OR (zeroExtend64(load32(tgid)) << 32)`. `differentOffsets(pid, tgid)` filters equal bindings. Two member rules project the two outputs from that relation.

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

Predicate keys belong to the caller and never select a special algorithm. This example observes an actual SP_EL0 read on a feasible path; it adds no built-in rule:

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

Register separate ordinary rules for the same target. `callArgument(scope("caller", "task_prio"), argument(0), "sink", 0, expression)` observes the first target call's argument, allowing explicit expansion of `task_prio`. `valueAt(scope("inline"), argument(1), RulePattern.UseKind.SUBTRACT_RESULT, expression)` observes a local subtraction without requiring a later return. [CodeRuleDslTest](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/CodeRuleDslTest.kt) compares complete Java and Kotlin multi-caller trees.

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

Caller names, labels and rule counts do not add votes. Reusing the same helper's binding instruction supplies one physical group; a separate inline binding site can supply another. Unproven separation is grouped conservatively. Different offsets remain `CONFLICT`, without majority selection. The caller remains responsible for supplying sources from the same kernel.

## Evidence and ownership

Check `result.usable()` before consuming the value. A candidate with `complete=false` retains a valid local witness without claiming exhaustive coverage. Native or contract failure clears the affected relation's candidates and records FAILED. Unsupported rules, absent input, unknown effects, unavailable adapters and conflicting symbols retain distinct outcomes.

For each Code `CandidateEvidence`, unwrap the observation, proof and selection, then inspect the candidate's complete set of equal-value witnesses:

```java
var observation = evidence.codeRule().orElseThrow();
var proof = observation.semanticProof().orElseThrow();
var indexes = evidence.codeSelection().orElseThrow().witnessIndexes();
```

Each witness exposes per-variable `offsetBindingSites()`; observation `instructions()` and `mapping()` explain their coordinates. Attempts retain coverage and symbol dependencies. Pure merge preserves these references and cannot promote incomplete Code coverage to complete.

`configured.extract(...)` owns preparation and closure. `configured.analyzer().analyzePrepared(request, resources)` uses the existing terminal `ExtractionOutcome`, borrows the resources and leaves their owner with the caller. Decoders close before the borrow ends. Default extraction and the no-argument analyzer have an empty rule set.

## Validate this branch

```sh
./gradlew :engine:test --tests '*Code*Test' :engine:sleighTest :engine:packagedSleighTest
```

Maintainer builds require JDK 21 for Gradle, JDK 25 to compile upstream sources with Java 17 output, JDK 17 for validation, CMake/Ninja/C++ to generate the pinned SLA, and Android build-tools 37.0.0 for R8. `:engine:prepareSleighSource` explicitly prepares the fixed clean Ghidra checkout; `-Pkse.ghidraSource=/absolute/path/to/ghidra` selects an existing checkout. The fixed official distribution is downloaded and verified as a build-only compilation reference. [backend.properties](../../engine/src/main/sleigh/backend.properties) owns identities; [sleigh-java.gradle.kts](../../engine/sleigh-java.gradle.kts) owns trimming and relocation. Consumers only need Java 17+ or Android API 31+. `javaSleighDifferentialTest` additionally builds the test-only JNI oracle on macOS arm64.

The decoder reads the bounded SLA resource from memory and verifies its fixed digest. Each open owns a Java runtime, per-window context and bounded identity ledger; close releases these references before resource borrows end. No library extraction, temporary files or `System.load` occurs in production. Ghidra and Guava runtime classes are relocated into a private KSE namespace and do not add consumer dependencies.

Android requires API 31+. Set SDK 37 and `ANDROID_HOME`, then run `:android:assembleRelease`. The AAR includes consumer keep rules and depends on the same-version Java engine. Production execution uses no NDK, ABI filter or `System.loadLibrary`. Default entry points still use an empty rule set.

Run `verifyReleaseJavaConsumer verifyReleaseAndroidConsumer` for fresh-cache, fixed-Maven local consumers. They verify current JAR/AAR digests and never upload. To run the minified APK on owned read-only emulators from installed API31/google_apis and API35/google_apis_ps16k arm64 system images, use `verifyReleaseAndroidConsumerDevices`. The APK uses library-supplied service keep rules; the sample only retains its own callable smoke entry and shared test-framework Kotlin names. Results and current limitations are recorded in [J2](../plan/MASTER-PLAN.md).

These gates establish synthetic-vector behavior, loading and lifecycle, not real kernel or physical-device support.
