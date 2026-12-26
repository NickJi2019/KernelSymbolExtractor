# Structured requests, CLI and output selection (unreleased)

**English** · [简体中文](cli_ZH.md) · [Documentation](../README.md)

The current `:cli` application binds JSON requests to the existing Java API and exports the complete report graph. It runs on Java 17+, adds no Maven coordinates, and is not part of the Android AAR. Existing Java/Kotlin callers keep using typed objects.

## Run a request

In the configured maintainer build environment:

```sh
./gradlew :cli:installDist
cli/build/install/kse/bin/kse extract --request request.json \
  --input kernel=Image --input symbols=System.map --output report.json
```

Move the complete `cli/build/install/kse` directory, including `bin`, `lib` and licenses. Running it requires neither Gradle, a Ghidra installation nor native libraries. Paths are command-line bindings; the document contains caller source IDs.

This request uses the existing PRIO rule. The caller must ensure that the Image and symbol table describe the same kernel:

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [
    {"id": "kernel", "kind": "arm64_image"},
    {"id": "symbols", "kind": "system_map"}
  ],
  "codeRules": {"includeBuiltins": true},
  "queries": [
    {"id": "prio", "kind": "member_offset", "typeName": "task_struct",
     "memberPath": ["prio"], "providers": ["arm64_disassembly"]}
  ]
}
```

Built-ins are off by default; the current set contains only PRIO, PID and TGID. The normalized output expands their actual AST. Query defaults match Java: kernel-image scope, one independent evidence family, and applicable providers. An explicit empty provider list is rejected.

The codec covers all 16 query kinds, 13 source declarations and six providers. Raw/sysfs BTF requires `target` (`aarch64_le` or `aarch64_be`); saved kallsyms requires `addressSpace`. An image/boot source can declare `textImageOffset` as a decimal string for initialized-object mapping. Existing [input limitations](../reference/inputs.md) still apply.

Device-tree queries reference a top-level view ID, for example this request fragment:

```json
{"views": [{"id": "active", "kind": "overlay",
  "baseChild": {"source": "base", "childIndex": 1},
  "overlays": [{"source": "overlays", "childIndex": 0}]}]}
```

Declare `base` and `overlays` in sources. Overlay order is significant. ELF children use `source`, `elfOffset`, and `elfTotalSize`, with decimal strings for the last two fields, instead of `childIndex`. A missing child never selects the first tree as a fallback.

Custom `codeRules.rules` contain frozen AST nodes, with tags such as `pattern.exists`, `pattern.returns`, and `expression.load`. Offset variables are referenced by name; constant `bits` are signed 64-bit decimal strings. Java/Kotlin lambdas are not serialized; the [DSL](code-rules.md) remains an authoring surface for this AST. Generated `request.schema.json` and `report.schema.json` are packaged at the CLI JAR root and available under `cli/build/generated/resources/schema/`. The codec and Java constructors additionally validate references, budgets and semantics.

## Read the report

A completed envelope contains `request`, `report`, `preparation`, `outputs` and `nodes`. Composite nodes have document-local IDs and `{"ref":"n…"}` references. Equal-valued but distinct source objects retain separate identities. IDs do not establish cross-report identity or a common kernel.

The original graph retains candidates, recovered candidates, attempts, supporting facts, damage/recovery, source conversions and coordinates, and Code proofs/witness selections. Preparation attempts are stored separately rather than fabricated as provider evidence. `outputs`, in query order, reference the same original results and candidates.

64-bit addresses, offsets and signed integers use decimal strings whose types are defined by their fields. Counts/indices are JSON integers, bytes are base64, and false remains a normal Boolean value. Null, missing candidates, false and incomplete coverage are distinct. Request read/write and report export are supported; JSON report import/merge is not.

## Optional selection, disabled by default

```java
var raw = report.result(query);            // Existing semantics
var normal = report.output(query);         // Same as output(query, false)
var chosen = report.output(query, true);   // Explicit opt-in
if (chosen.outputUsable()) {
    var value = chosen.selectedCandidate().orElseThrow().value();
}
```

The CLI switch is `--auto-select`. Original `FactState`, completeness, policy satisfaction and `usable()` remain unchanged. The separate output state `CONFLICT_WITH_USABLE_VALUE` means that selection permits a value while the raw report still has a conflict.

Policy `independent-evidence-v1` first qualifies evidence, then uses the existing independence owner to group it. Reused physical proof, repeated helpers and changed labels add no votes. A group containing different values is mixed and supports neither value. Every evidence family has equal total weight. Agreement is the mean of each family's support fraction, returned as an exact fraction, **not a probability of correctness**.

| Situation | Decision |
|---|---|
| Already usable | Preserve the original value |
| One value plus explained gaps | Missing paths are abstentions; promotion requires at least two independent qualified supports and the original policy |
| Distinct values | A unique leader needs at least three support groups, agreement at least 3/4, support minus opposition and mixed groups at least two, and the original policy |
| Tie, open analysis, truncation, damage or dependency conflict | Do not promote |

Within one family, `v,v,gap,gap` has agreement 1 and path coverage 2/4. `v,v,w,gap` has a real conflict and agreement 2/3, which fails the conflict gate. `v,v,v,w,gap` may select v while retaining w and the raw conflict.

A missing symbol does not establish that inlining or optimization caused it. Each voting Code observation must itself be complete; partially evaluated Any relations and open proofs are not repaired by other votes. Incomplete non-Code reports without local closure evidence also abstain conservatively. The explanation retains groups, per-candidate/per-family statistics, coverage routes, excluded evidence and blockers.

## Files, failures and limits

Inputs are caller-supplied regular files copied into private stable snapshots, limited to 512 MiB per source and 1 GiB per invocation. Existing parser/decompression limits still apply. Requests are limited to 8 MiB UTF-8, depth 64, 64 KiB per string, 64 sources and 1024 queries. Unknown fields/revisions, duplicate keys and invalid references are rejected.

The output target must not exist. A complete temporary file in the same directory is published by an atomic hard-link creation, without replacing a competing destination. Filesystems without hard-link support fail explicitly. Inputs are closed before publication. `--output -` emits one JSON stream; diagnostics go to stderr. A broken pipe cannot guarantee a complete document at the receiver. If temporary-link cleanup fails after publication, the complete target remains and the exit code is 3.

| Exit | Meaning |
|---|---|
| 0 | Complete document written; all query outputs usable, including explicitly selected conflicts |
| 1 | Complete document written; at least one output unusable |
| 2 | Invalid arguments, document or bindings |
| 3 | Hard failure, I/O, output or cleanup failure |
| 130 | Calling-thread cancellation; OS signal exit status remains JVM/OS-owned |

When writable, hard failures use `terminal: "failed"` with named phase/reason/detail and no fabricated FactReport. The CLI does not fetch proc/sysfs/network inputs or publish Maven artifacts.
