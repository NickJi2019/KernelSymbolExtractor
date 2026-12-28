# Author structured Code rules

**English** · [简体中文](code-rules_ZH.md)

[Documentation home](../README.md) · [Use Code](code-provider.md) · [Rule contract](../reference/code-rules.md) · [API entry points](../reference/api.md)

This guide is for Java/Kotlin callers writing rules. To load an existing rule set or read its report, use the [Code provider guide](code-provider.md). **Capture, explicit-address, atomic and memory-domain extensions are unreleased**: use this branch checkout for these nodes; do not assume Maven 1.0.0 contains them. See [unreleased changes](../release-notes/unreleased.md).

Java factories and the Kotlin DSL build the same immutable AST. Construction validates the model without reading an image. Field names do not select specialized algorithms. `CodeRules.builtin()` is currently empty; callers supply rules.

## Start with a Java rule

Factories return public Java nodes directly, without a Kotlin receiver. This fragment uses the existing basic authoring form:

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

`returnsAll` requires the same binding at every feasible normal return: read a 32-bit member through argument 0, subtract 100, and return it. Analysis finds the offset; the rule does not hard-code it.

## Write PRIO and PID/TGID in Kotlin

```kotlin
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRoot.SystemRegister.SP_EL0

val rules = codeRules {
    val prio = offset("prio")
    val priority = inFunction("task_prio") {
        val task = argument(0)
        returnsAll(load32(task + prio) - u32(100))
    }
    memberOffset("task_struct", "prio", prio, priority)

    val pid = offset("pid")
    val tgid = offset("tgid")
    val packed = inFunction("bpf_get_current_pid_tgid") {
        val task = systemRegister(SP_EL0)
        val value = signExtend64(load32(task + pid)) or
            (zeroExtend64(load32(task + tgid)) shl 32)
        returnsAll {
            case(task.isZero(), bits64(-22))
            case(task.isNonZero(), value)
        }
    }
    val relation = allOf(packed, differentOffsets(pid, tgid))
    memberOffset("task_struct", "pid", pid, relation)
    memberOffset("task_struct", "tgid", tgid, relation)
}
val configured = KernelExtractors.withCodeRules(rules)
```

This expresses the same rules as the [complete Java sample](../../samples/code-rules/java/example/TaskRules.java). The sample targets Android 5.10 ARM64, has not been broadly validated, and is not a cross-kernel support claim.

`inFunction` returns a relation; `memberOffset` or `codePredicate` registers it as a rule. A function block must declare one terminal relation rather than rely on its last expression. Roots and expressions cannot cross function blocks. PID/TGID share a relation but project separate variables; `differentOffsets` only filters existing bindings.

## Choose a relation

| Need | Authoring form |
|---|---|
| Match every normal return | `returnsAll` |
| Observe a local instruction result | `valueAt` |
| Match several arguments of one call | `callArguments` |
| Match the address and value of one store | `store` |
| Observe a comparison without asserting its result | `compareAt` |
| Retain a value and continue in the same execution | `captureValue` |
| Join bindings / combine alternatives | `allOf` / `anyOf` |

`allOf` is a natural join, not “execute A then B.” Use captures for sequencing. See [relations and scope](../reference/code-rules.md#relations) for exact semantics.

## Capture an actual value and continue

This Java fragment reuses the static imports above and additionally imports `api.ScalarWidth`:

```java
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;

var d = offset("real_cred");
var credential = capture("credential", ScalarWidth.U64);
var s = scope("get_task_cred");
var relation = captureValue(s, credential, RulePattern.UseKind.LOAD_RESULT,
    read64(addressOf(argument(0), d)),
    compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(credential), bits64(0)),
    valueAt(s, argument(0), RulePattern.UseKind.LOAD_RESULT,
        read32(capturedValue(credential))));
```


The condition restricts the captured value; the child continues in the same state. It neither reruns the function nor rereads the same address. Empty or unknown domains do not prove absence, and behavior outside the condition is not accepted. [Address and event examples](../../samples/code-rules/address-relations.md) include Kotlin and atomic forms.

## Cross-check independent callers

Register separate rules for the same target: for example, use `callArgument` for a caller argument and `valueAt` for an inline operation. Then request independent evidence:

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = configured.extract(sources, query);
var result = report.result(query);
```

This fragment assumes `configured` has multiple source rules and the caller supplies `sources`. A policy does not create sources. Different names, labels or rule counts do not add votes; the same binding instruction in a shared helper remains one group. Separate inline sites may add support. Known differing values remain a conflict. The caller ensures inputs belong to the same kernel.

## Consume the result or use CLI

Check `result.usable()` before taking a candidate. Sufficient local support can give `usable=true` with `complete=false`; it is not an all-path proof and does not require automatic selection. See the [evidence contract](../reference/code-rules.md#evidence) for boolean false, explicit return relations and unknown results.

CLI serializes the AST, not Kotlin lambdas. Consult [node tags and fields](../reference/code-rules.md#wire) and the [complete basic request](../../samples/code-rules/requests/task-offsets.json) when writing requests; invocation is covered by the [CLI guide](cli.md).

Before declaring private memory, disjoint spans or atomic results, read the [conditional-domain boundaries](../reference/code-rules.md#memory). These declarations are caller premises, not inferred facts.
