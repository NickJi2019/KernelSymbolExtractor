# Code rule contract

**English** · [简体中文](code-rules_ZH.md)

[Documentation home](../README.md) · [Author rules](../guides/code-rules.md) · [API entry points](api.md)

This page describes the Code rule model in 1.1.0. Java factories, the Kotlin DSL and CLI share one immutable model. Exact signatures are defined by [CodePatterns](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodePatterns.java), [CodeExpression](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodeExpression.java), [RulePattern](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/RulePattern.java) and generated Javadoc.

## From the query target to a read

```mermaid
flowchart TD
    CodeRuleSet --> CodeRule
    CodeRule --> CodeTarget
    CodeRule --> RulePattern
    RulePattern --> CodeExpression
    RulePattern --> CodeCondition
    RulePattern --> CodeCapture
    CodeCondition --> CodeExpression
    CodeExpression --> CodeRoot
    CodeExpression --> OffsetVariable
    CodeExpression --> CodeCapture
```

A rule names the question. Its pattern identifies the event to inspect and its expression describes how the observed value was computed. An `OffsetVariable` stands for an unknown displacement. A `CodeCapture` holds a value observed at a specific event. Patterns and expressions can each nest.

<a id="expressions"></a>
## Values, addresses and read identity

| Node | Contract |
|---|---|
| `Load(width, offset)` | Reads through the relation’s implicit root; existing forms remain valid. |
| `RootValue` / `OffsetValue` / `Add` | Express a root value, unknown offset and explicit address; address calculation alone does not read memory. |
| `Read(width, address)` | Reads an explicit address, including nested reads; repeated use of the same Read within one event must match one read identity. |
| `CodeCondition` | Equal-width EQUAL, NOT_EQUAL, SIGNED_LESS or UNSIGNED_LESS; the operator declares signedness. |
| `Select` | Both arms have equal width; values from different arms cannot be combined as one path. |
| `CodeCapture` / `CapturedValue` | A named, width-qualified lexical capture and its reference. |

`Read` carries its address; `Load` depends on the relation root. Store, CallArguments and CompareAt have no implicit root and reject Load. Later reads at the same address are fresh observations; captures and writes do not automatically stabilize memory.

<a id="relations"></a>
## Relations and scope

| Relation | Matching and completion |
|---|---|
| `Returns` | Requires a feasible normal return and one binding satisfying all required returns; open coverage cannot provide an all-return witness. |
| `ValueAt` | Observes a local relation at the selected instruction result or use. |
| `CallArgument` / `CallArguments` | Arguments before the first target call; all inputs come from one call and positions are distinct. |
| `Store` | Address and value of one ordinary store, not an exclusive store. |
| `CompareAt` | A comparison event, not an assertion that its runtime result is true. |
| `Guarded` | Restricts an entry argument/system root to a zero/nonzero domain in one scope; makes no claim outside it. |
| `All` / `Any` | Natural join / union, not execution sequence. All requires equal bindings for shared variables. |
| `DifferentOffsets` | Filters existing bindings rather than producing them. |
| `Exists` | Observes an actual neutral instruction event; declaring a root is not an event. |

Only explicitly admitted callees are expanded. Executing a callee preserves its computed return state without restoring old volatile values. Indirect calls require an aligned constant target inside the mapping; otherwise they report `code.call_target_unproven`. Symbol names do not imply callback targets or return behavior.

A capture binds offsets and the actual value at the first matching event, then executes remaining instruction effects before continuing its child in the same state. Conditions may use bound captures, entry roots, constants and solved offsets, but cannot add reads. Complete-rule construction rejects free references, duplicate names, width mismatch, cross-scope children and independent All/Any children used as a sequence. `ConditionDomain` and `ConditionDomainExcluded` retain admitted/excluded domains; empty or unknown domains do not prove absence.

<a id="atomic"></a>
## Atomic events

`AtomicAccess` matches the first atomic write attempt on each prefix. A different kind or known input mismatch ends that prefix rather than skipping to the next attempt. It does not prove success, lock ownership or memory ordering.

| Operation | Inputs | `CaptureAtomicResult` value |
|---|---|---|
| `EXCLUSIVE_STORE` | Stored value | U32 status regardless of data width; modeled monitor relationships distinguish success 0 / failure 1. |
| `COMPARE_EXCHANGE` | expected, update | Old memory value at access width. |
| `SET` / `CLEAR` / `ADD` | Mask / addend | Old memory value at access width. |

`EXCLUSIVE_LOAD_RESULT` retains exclusive-read identity and is not ordinary LOAD_RESULT. `OnFirstAtomic` selects the first event kind and gives the child that same event; kinds include exclusive reads and the writes above. Declaring status=0 cannot repair an unknown monitor. Later reads stay fresh; traps, unknown calls and unproved retry loops retain unknown outcomes.

<a id="memory"></a>
## Private memory and separation premises

The caller owns these premises. Reports preserve their conditional domains; they are not inferred ownership or NoAlias facts.

| Model / Kotlin entry | Premise and boundary |
|---|---|
| `CodePrivateRegion` / `privateMemory` | Entry general register 0–29, finite signed displacement, 1–16384 bytes. The interval is valid, exclusively owned and free of asynchronous modification for the invocation and interpreted callees, disjoint from the stack and other declared intervals. No initial contents are supplied. |
| `CodeMemorySpan` / `separateMemory` | A finite interval through an entry argument, system root or mapped global is disjoint from the child’s private regions. It does not make ordinary memory private or immutable. PointerLoad is not a stable entry root. |
| `CodeMemoryAccess` / `separateAccess` | An explicit U64 address pattern and exact access width. Read-derived addresses are allowed, but unknown offsets and captures are not; each access is matched afresh. |

Unknown aliasing writes invalidate private slots. Partial overlap, wrong width or a mismatched address cannot preserve them. Declarations do not permit private-pointer escape, summarize unknown calls or stabilize shared atomic reads. Actual use records `code.declared_region_access_checked`, `code.declared_separation_applied` or `code.declared_access_separation_applied`. Interpret original and additionally constrained requests separately.

### Construction constraints

- `withPrivateMemory` takes 1–4 regions with distinct entry registers. Nested private domains and children that directly combine `All`, `Any` or `DifferentOffsets` are invalid.
- Each separation wrapper takes 1–16 distinct declarations. Span lengths and access widths are 1–16384 bytes. Interval ends must fit a signed 64-bit integer.
- When combining wrappers, use `WithAccessSeparation → WithMemorySeparation → WithPrivateMemory` from outside in. Either separation wrapper may be omitted. `Guarded` and `OnFirstAtomic` may intervene. Separation without a private domain raises `ModelConstructionException`.
- A span using the same argument as a private region must not overlap it. An access pattern cannot use a private entry register as an argument root, even at another displacement.

<a id="evidence"></a>
## Usability, coverage and failure

`usable()` requires state `VALUE`, a unique candidate satisfying the query policy, and either complete coverage or the local Code conditions below. Automatic selection is optional. See the [coverage and usability example](../tutorials/first-code-rule.md#local).

When `complete() == false`, all of the following must hold:

- Every piece of candidate evidence has a ready source, a completed provider attempt and a Code witness selection. Its matching observation has witnesses, a satisfied semantic check and at least one satisfied `LocalSupport` obligation with a closed local domain.
- Every attempt has a Code observation and none failed. Alongside qualified local matches, complete observations and the terminals `INCOMPLETE`, `NO_INPUT` and `UNSUPPORTED` are accepted. The result has no diagnostics or recovered candidates.
- Dependencies are recursively complete, free of diagnostics and recovered candidates, and usable. A completed symbol lookup with no candidate is also allowed.

For example, a candidate backed by both Code and BTF evidence cannot use this exception even when both report the same offset.

Local LOAD_RESULT search uses width/data-dependency leads, then interprets actual roots, conditions, memory and calls; static shape alone is not evidence. Sufficient support can end further paths while other declared sources retain their attempts. `LocalSupport` records a satisfied local relation without claiming exhaustive coverage. Unsearched paths do not prove absence; negative predicates require a nonempty closed domain, and explicit Returns retain all-return requirements.

Visiting a target address does not exhaust other states reaching that address. The query's support policy determines when local evidence is sufficient; a one-source policy does not request exhaustive collection of every possible conflicting path. Encountered failures remain failures, but a local query does not execute an unrelated suffix merely to discover whether it would fail.

`CodeWitnessSelection` selects a nonempty same-value subset within its observation; the observation retains all witnesses. Physically overlapping evidence is grouped conservatively, and labels or rule counts do not add votes. Boolean witnesses carry predicateValue; missing or unknown evidence cannot imply false.

Inspect all obligations rather than just the first reason, including `code.path_unproven`, `code.call_target_unproven`, `code.trap_resume_unproven` and `code.search_not_exhausted`. `EvaluationStop` retains stop reasons. Backend/contract failures clear affected relation candidates and report FAILED. `StateInvariant` records invariant state for an event domain, not loop termination.

Production has no default semantic work quotas; cancellation and input validation remain active. This does not guarantee completion in finite time or memory. Explicit diagnostic mode `-Dkse.debug.semanticLimits=true` must be set before provider initialization; its exhaustion means incomplete work, not unsatisfiability. Unsupported conditions, sparse correlations or potentially overflowing scaled relations remain unknown.

The supported conservative projection of ICC_PMR_EL1 reads/writes does not supply known values; reads after writes remain unknown. It does not establish access permission, interrupt state, exception recovery or waiting progress. A finite unknown scalar arm can retain values equal on both sides; dependent unknowns cannot invent addresses or matches.

<a id="wire"></a>
## CLI node tags and fields

Nodes use a `node` tag and the fields below. This table covers rule expressions and relations; see the [CLI guide](../guides/cli.md) for the request envelope. Generated `request.schema.json` / `report.schema.json` use the same codec registrations; tags are not Kotlin function names. Integer bits use signed decimal strings; widths and enums use model-defined values.

Start with the [capture request](../../samples/code-rules/requests/captured-value.json). A `capture` is an object with a `name` and `width`. Repeat the same declaration at each reference. Use enum tags such as `not_equal` for `operator`. Encode `bits` and `byteOffset` as decimal strings, `index` and `byteSize` as JSON integers, and `inputs`, `operands`, `regions`, `spans` and `accesses` as arrays. Offset references use variable names.

Run `./gradlew :cli:generateSchemas` and find the `node` in `cli/build/generated/resources/schema/request.schema.json` for field types and required properties. The model still rejects unbound captures and width mismatches in structurally valid JSON. Report nodes can use `ref` links as shown in [your first rule](../tutorials/first-code-rule.md).

| `node` | Fields |
|---|---|
| `expression.root_value` | `root` |
| `expression.offset_value` | `offset` |
| `expression.add` | `left`, `right` |
| `expression.read` | `width`, `address` |
| `expression.select` | `condition`, `whenTrue`, `whenFalse` |
| `code_condition` | `operator`, `left`, `right` |
| `pattern.call_input` | `index`, `expression` |
| `pattern.call_arguments` | `scope`, `callee`, `inputs` |
| `pattern.guarded` | `root`, `guard`, `child` |
| `pattern.atomic_access` | `scope`, `kind`, `address`, `operands` |
| `pattern.store` | `scope`, `address`, `value` |
| `pattern.compare_at` | `scope`, `condition` |
| `code_capture` | `name`, `width` |
| `expression.captured_value` | `capture` |
| `code_memory_access` | `address`, `byteSize` |
| `pattern.with_access_separation` | `accesses`, `child` |
| `code_memory_span` | `root`, `byteOffset`, `byteSize` |
| `pattern.with_memory_separation` | `spans`, `child` |
| `code_private_region` | `entryRegister`, `byteOffset`, `byteSize` |
| `pattern.with_private_memory` | `regions`, `child` |
| `pattern.on_first_atomic` | `event`, `child` |
| `pattern.capture_value` | `scope`, `capture`, `kind`, `expected`, `condition`, `child` |
| `pattern.capture_atomic_result` | `capture`, `access`, `condition`, `child` |
| `expression.load` | `width`, `offset` |
| `expression.constant` | `width`, `bits` |
| `expression.subtract` | `left`, `right` |
| `expression.bit_and` | `left`, `right` |
| `expression.bit_or` | `left`, `right` |
| `expression.zero_extend` | `input`, `width` |
| `expression.sign_extend` | `input`, `width` |
| `expression.shift_left` | `input`, `amount` |
| `pattern.return_case` | `guard`, `expression` |
| `pattern.returns` | `scope`, `root`, `cases` |
| `pattern.call_argument` | `scope`, `root`, `callee`, `argument`, `expression` |
| `pattern.value_at` | `scope`, `root`, `kind`, `expression` |
| `pattern.exists` | `scope`, `event` |
| `pattern.all` | `children` |
| `pattern.any` | `children` |
| `pattern.different_offsets` | `left`, `right` |

Existing node shapes remain. New tags do not make older CLIs able to decode them. Request/report format revisions are unchanged; older programs may reject unknown tags, so use a matching version that understands every node. Exhaustive Java consumers of sealed hierarchies must add cases. Diagnostics and construction errors are not no-match results.
