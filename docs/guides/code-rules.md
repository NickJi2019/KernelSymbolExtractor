# Author structured Code rules

**English** · [简体中文](code-rules_ZH.md)

[Documentation home](../README.md) · [Use Code](code-provider.md) · [Rule contract](../reference/code-rules.md) · [API entry points](../reference/api.md)

This guide is for Java/Kotlin callers writing rules. To load an existing rule set or read its report, use the [Code provider guide](code-provider.md). **Capture, explicit-address, atomic and memory-domain extensions are unreleased**: use this branch checkout for these nodes; do not assume Maven 1.0.0 contains them. See [unreleased changes](../release-notes/unreleased.md).

Java factories and the Kotlin DSL build the same immutable AST. Construction validates the model without reading an image. Field names do not select specialized algorithms. `CodeRules.builtin()` is currently empty; callers supply rules.

[Run the synthetic example](../tutorials/first-code-rule.md) first, then construct the same relation in Java or Kotlin.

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

This Java fragment reuses the static imports above and additionally imports `io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth`:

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

## Observe a boolean event

Look for an actual read of `SP_EL0`. In Java, add `io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery` to the earlier imports. Supply the image and symbol map as `sources`.

```java
var query = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
var event = exists(scope("remove_waiter"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
var rule = CodeRules.codePredicate(query.key(), event);
var extractor = KernelExtractors.withCodeRules(new CodeRuleSet(java.util.List.of(rule)));
var result = extractor.extract(sources, query).result(query);
if (result.usable()) {
    System.out.println(result.candidates().get(0).value().value());
}
```

```kotlin
val rules = codeRules {
    val event = inFunction("remove_waiter") { exists(systemRegisterRead(SP_EL0)) }
    codePredicate("remove_waiter.reads_sp_el0", where = event)
}
```

A feasible read supports `true`. A `false` result requires a nonempty, fully checked domain with no match. A missing symbol or partial search cannot establish `false`.

<a id="callers"></a>
## Cross-check independent callers

Register separate rules for the same target: for example, use `callArgument` for a caller argument and `valueAt` for an inline operation. Then request independent evidence:

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;

var configured = KernelExtractors.withCodeRules(example.AddressTaskRules.prioritySources());
var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var result = configured.extract(sources, query).result(query);
```

Add [AddressTaskRules.java](../../samples/code-rules/java/example/AddressTaskRules.java) to your sources. `prioritySources()` registers three rules. `task_prio` checks the return, `caller` checks argument 0 passed to `sink`, and `inline` checks a subtraction through argument 1. Adapt the example symbol names to your input.

```kotlin
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.UseKind.SUBTRACT_RESULT

val rules = codeRules {
    val prio = offset("prio")
    val helper =
        inFunction("task_prio") {
            val task = argument(0)
            returnsAll(load32(task + prio) - u32(100))
        }
    val caller =
        inFunction("caller", callees = listOf("task_prio")) {
            val task = argument(0)
            callArgument("sink", 0, load32(task + prio) - u32(100))
        }
    val inline =
        inFunction("inline") {
            val task = argument(1)
            valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))
        }
    memberOffset("task_struct", "prio", prio, helper)
    memberOffset("task_struct", "prio", prio, caller)
    memberOffset("task_struct", "prio", prio, inline)
}
```

Assume usable dependencies and explained gaps. Offsets are illustrative.

| Return | Argument | Inline | Policy requiring two independent groups |
|---|---|---|---|
| 48 | — | 48 | Passes if binding sites are independent |
| 48 | 48 | — | One group if both use the same read |
| 48 | — | — | Insufficient support |
| 48 | 48 | 52 | Conflict retained |

## Consume the result or use CLI

Check `result.usable()` before taking a candidate. Sufficient local support can give `usable=true` with `complete=false`; it is not an all-path proof and does not require automatic selection. See the [evidence contract](../reference/code-rules.md#evidence) for boolean false, explicit return relations and unknown results.

CLI serializes the AST, not Kotlin lambdas. Consult [node tags and fields](../reference/code-rules.md#wire) and the [complete basic request](../../samples/code-rules/requests/task-offsets.json) when writing requests; invocation is covered by the [CLI guide](cli.md).

Before declaring private memory, disjoint spans or atomic results, read the [conditional-domain boundaries](../reference/code-rules.md#memory). These declarations are caller premises, not inferred facts.
