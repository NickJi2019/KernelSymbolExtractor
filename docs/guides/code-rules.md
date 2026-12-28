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

<a id="derive"></a>
## Choose constraints from source

For `return p->prio - 100;`, the unknown is the byte displacement from `p`. Check the field width, expanded constant and function arguments for the target build. Here we assume that argument 0 is `p`, the read is 32 bits wide and the subtraction uses 100.

Choose a relation that distinguishes the field from its neighbors. Each row is an alternative inside a Kotlin `inFunction` block using `task` and `prio` from the example above.

| Observed behavior | Relation | What else could match? |
|---|---|---|
| The function returns the computation directly | `returnsAll(load32(task + prio) - u32(100))` | Another field with the same return formula |
| Inlining preserves the subtraction but its result feeds more operations | `valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))` | Another field reduced by 100 in the same function |
| Only a read is identifiable | `valueAt(LOAD_RESULT, load32(task + prio))` | Other 32-bit fields on the same object |

The last two rows use constants from `RulePattern.UseKind`. After inlining, check which caller argument supplies the object. If the subtraction also disappears, look for a call argument or another use that distinguishes the field. Relying on width alone can [select 72 instead of 48](../tutorials/first-code-rule.md#local).

Add an unrelated read, then change the target displacement. The rule should ignore the first change and follow the second. If several fields still qualify, add [independent sources](#callers) and inspect their binding sites. Repeating the same read cannot resolve the ambiguity.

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

Both examples take a `List<KernelSource>` containing an Image and System.map from the same kernel. As in the CLI request below, `ProviderSelection` restricts the query to Code. `AllowIndependentRecipes` requires two independent groups of Code evidence. Setting the policy alone still allows other applicable providers to participate.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.List;

class PriorityExample {
    static void printPriorityOffset(List<KernelSource> sources) {
        var extractor = KernelExtractors.withCodeRules(example.AddressTaskRules.prioritySources());
        var query = new FactQuery.MemberOffset(
                FactScope.kernelImage(), "task_struct", List.of("prio"),
                new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2),
                ProviderSelection.of(ProviderKind.ARM64_DISASSEMBLY));
        var result = extractor.extract(sources, query).result(query);
        if (result.usable()) {
            System.out.println(result.candidates().get(0).value().value());
        } else {
            System.out.println("No usable offset, state=" + result.state());
        }
    }
}
```

Add [AddressTaskRules.java](../../samples/code-rules/java/example/AddressTaskRules.java) to your sources. `prioritySources()` registers three rules. `task_prio` checks the return, `caller` checks argument 0 passed to `sink`, and `inline` checks a subtraction through argument 1. Adapt the example symbol names to your input.

```kotlin
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.UseKind.SUBTRACT_RESULT

fun printPriorityOffset(sources: List<KernelSource>) {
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
    val query = FactQuery.MemberOffset(
        FactScope.kernelImage(), "task_struct", listOf("prio"),
        VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2),
        ProviderSelection.of(ProviderKind.ARM64_DISASSEMBLY)
    )
    val result = KernelExtractors.withCodeRules(rules).extract(sources, query).result(query)
    if (result.usable()) {
        println(result.candidates().single().value().value())
    } else {
        println("No usable offset, state=" + result.state())
    }
}
```

### Tell missing, repeated and conflicting evidence apart

From the repository root run `./gradlew :cli:installDist`, then `python3 samples/code-rules/compare-prio.py`. The last four cases of the [sample](../../samples/code-rules/compare-prio.py) use the three relations above with a Code-only query, two required independent groups and default output selection. Numbers are byte offsets. A dash means the synthetic symbol map omits that function.

| Case | task_prio | caller | inline | Report and action |
|---|---|---|---|---|
| `missing` | 48 | — | 48 | Two independent reads support a usable 48. The missing source contributes no opposing vote |
| `agree` | 48 | 48 | 48 | Each function reads the field independently. The output is 48 |
| `conflict` | 48 | 48 | 52 | 48 passes the policy, but 52 remains a competing candidate. With `state=conflict` the default output selects neither |
| `relay` | 48 | 48 | — | `caller` forwards the return of `task_prio` to `sink`, sharing one read. The state is `value`, but 48 has `policySatisfied=false` |

Each candidate lists its policy decision and supporting read sites. In `relay`, `caller@256` and `task_prio@256` refer to the same byte position in the image. The two rule labels count as one group. Conversely, in `split` one rule supports two candidates.

```text
split         1  conflict      yes       no           -
  candidate 48  policy unmet  task_prio@260
  candidate 52  policy unmet  task_prio@268
```

- **Trace a candidate** by following its `evidence` in `rawResult.candidates`. For each Code entry, use `codeSelection.witnessIndexes` to select the corresponding witnesses in that entry’s `codeRule.semanticProof.witnesses`. Each sample rule binds one offset, so the sample prints the read sites from each selected witness’s `offsetBindingSites`. A single `semanticProof.byteOffset` cannot represent both candidates above.
- **Investigate missing values** through `rawResult.attempts` and the reasons for observations that contributed no candidates. A missing symbol produces `code.no_match` here. Check symbol lookup dependencies before attributing a missing match to inlining.

**Independent sites can both read the same wrong field.** Both branches in `weak` read the unrelated field at 72 first. The candidate passes the policy but identifies the wrong field. Keeping the subtraction by 100 in `specific` yields 48 at both sites. Combine relations that distinguish the field in different ways when possible.

## Consume the result or use CLI

Check `result.usable()` before taking a candidate. Sufficient local support can give `usable=true` with `complete=false`; it is not an all-path proof and does not require automatic selection. See the [evidence contract](../reference/code-rules.md#evidence) for boolean false, explicit return relations and unknown results.

CLI serializes the AST, not Kotlin lambdas. Consult [node tags and fields](../reference/code-rules.md#wire) and the [complete basic request](../../samples/code-rules/requests/task-offsets.json) when writing requests; invocation is covered by the [CLI guide](cli.md).
The caller supplies [private memory and disjoint spans](../reference/code-rules.md#memory) as premises. Use [`CaptureAtomicResult`](../reference/code-rules.md#atomic) to capture the old value or status from an atomic event. Constraining status to zero cannot establish success when the exclusive monitor relationship is unknown.
