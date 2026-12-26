# Author structured Code rules (unreleased)

**English** · [简体中文](code-rules_ZH.md)

[Documentation](../README.md) · [API](../reference/api.md) · [Compatibility changes](../release-notes/unreleased.md)

This page describes the current source branch, **not Maven 0.1.0**. The Java AST, Kotlin DSL, evaluator and production SLEIGH provider are connected. The JAR contains the macOS arm64 native library, pinned SLA and one backend service. The Android AAR supplies arm64-v8a native code and uses the same engine adapter and SLA. Callers provide no backend paths. Unsupported JVM platforms or missing libraries produce `code.decoder_native_unavailable`; applicable rules without an Image produce `code.no_input`. There is no fallback.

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

`inFunction` returns a relation; only `memberOffset` registers a rule. Each function block must declare exactly one terminal relation. Builders close on normal and exceptional exits, captured expressions cannot cross function scopes, and the resulting rule set is deeply immutable. Construction performs validation without input I/O. Field names are the rule author's semantic declarations; they do not select specialized algorithms.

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

Building currently requires macOS arm64, JDK 21, Homebrew CMake/Ninja and an existing clean Ghidra checkout at revision `8ca9077040cc43cd790babcfccf19475622a3e9a`. Select it with `-Pkse.ghidraSource=/absolute/path/to/ghidra`; the default retains the local research location. The build never downloads a substitute. [backend.properties](../../engine/src/main/sleigh/backend.properties) owns the source and SLA identity; [engine/sleigh.gradle.kts](../../engine/sleigh.gradle.kts) owns build and packaging. Runtime loading uses bundled resources only. The provenance/packaging tasks explicitly opt out of Gradle configuration caching, so Gradle discards that cache entry.

On the JVM, verified native bytes are extracted into a private directory and loaded; the owned file and directory are immediately deleted. SLA bytes enter JNI directly from memory. Identity, length or digest mismatches reject loading, and cleanup failures remain distinct. Each resource analysis owns its decoder and closes it before returning; the classloader owns the VM-loaded library.

Android requires API 31+ and arm64-v8a. Builds use SDK 37, NDK `28.2.13676358` and CMake `3.22.1`; set `ANDROID_HOME` and run `:android:assembleRelease`. Consumer keep rules are included in the AAR. Android uses `System.loadLibrary` without a caller `Context` or path. Default entry points still use an empty rule set.

For local consumer verification, run `stageCodeConsumerArtifacts`, then run `verifyResolvedKseArtifacts assembleRelease assembleReleaseAndroidTest` in `samples/android-consumer` with fixed `kseVersion=0.1.0` and the generated `stagedRepository`. Staging compares the current JAR/AAR by digest and never runs publish; it does not alter published 0.1.0. Release instrumentation retains the shared Kotlin stdlib for its test framework. KSE itself is shrunk by R8, with backend/JNI retention supplied by the AAR.

These gates establish synthetic-vector behavior, loading and lifecycle, not real kernel or physical-device support.
