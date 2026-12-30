# KSE command line

**English** · [简体中文](cli_ZH.md) · [Documentation](../README.md) · [v1.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v1.1.0)

Download one ZIP. Both launchers accept the same request and produce the same JSON report. Keep the extracted directory intact.

| Run on | Download | Requirements |
|---|---|---|
| macOS · Linux · Windows | [kse-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-1.1.0.zip) | Java 17+ |
| Android shell | [kse-android-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-android-1.1.0.zip) | Android 12+ (API 31+) · ADB |

[Example](#first-query) · [JVM](#jvm) · [Android](#android) · [Results](#read-the-report) · [Exit codes](#files-failures-and-limits)

## First query

In an empty directory, save the following line as `System.map`. This small test file defines one symbol at address `0x1020`.

```text
0000000000001020 T demo_symbol
```

Save this as `request.json` in the same directory. The source ID `symbols` connects the request to the file passed with `--input symbols=System.map`.

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [{"id": "symbols", "kind": "system_map"}],
  "queries": [{
    "id": "demo",
    "kind": "symbol_lookup",
    "symbolName": "demo_symbol",
    "addressSpace": "static_virtual"
  }]
}
```

Put the downloaded ZIP beside these files and follow **one** platform section. Use a fresh output name each time. KSE never overwrites a report.

## JVM

**macOS · Linux**

```sh
unzip kse-1.1.0.zip
./kse-1.1.0/bin/kse extract --request request.json \
  --input symbols=System.map --output report.json
```

**Windows PowerShell**

```powershell
Expand-Archive .\kse-1.1.0.zip -DestinationPath .
.\kse-1.1.0\bin\kse.bat extract --request request.json --input symbols=System.map --output report.json
```

## Android

Run these commands from a POSIX shell on the computer with ADB connected. The launcher uses Android’s `app_process`. No APK installation or Java runtime on the device is required.

If `adb devices` lists multiple targets, select one with `export ANDROID_SERIAL=emulator-5554`, substituting its serial number.

```sh
unzip kse-android-1.1.0.zip
dir=$(adb shell mktemp -d /data/local/tmp/kse.XXXXXX) || exit 1
adb push kse-android-1.1.0 request.json System.map "$dir/"
adb shell chmod 755 "$dir/kse-android-1.1.0/bin/kse"
adb shell "$dir/kse-android-1.1.0/bin/kse" extract \
  --request "$dir/request.json" --input symbols="$dir/System.map" \
  --output "$dir/report.json"
adb pull "$dir/report.json" android-report.json
```

The process runs as the current shell user. Input snapshots use the first configured directory among `KSE_TMPDIR`, `TMPDIR` and the default `/data/local/tmp`. It must exist and be writable. Android below API 31 exits with code 2.

## Read the report

Expect exit code `0` and `"terminal": "completed"`. In this example the address is the decimal string `"4128"`, equal to `0x1020`. With [jq](https://jqlang.org/), follow the first output to its selected value. For Android use `android-report.json` in the last line.

```sh
jq -r '
  (.nodes | INDEX(.id)) as $nodes
  | $nodes[.outputs[0].ref]
  | select(.outputUsable)
  | $nodes[.selectedCandidate.ref]
  | $nodes[.value.ref].value
' report.json
```

A completed request can still have missing or conflicting values. Check `outputUsable` for each query. Use `--output -` to send JSON to stdout.

### Report fields

| Field | What to look for |
|---|---|
| `request` | The original request and query order. |
| `outputs` | One entry per query. Follow `selectedCandidate` for the value or `rawResult` for unresolved disagreements. |
| `nodes` | Match each `ref` to an `id`. IDs are local to one report and cannot establish a shared kernel. |
| `report` | Candidates, evidence, recovery details and provider attempts. |
| `preparation` | Input preparation and conversion attempts. |

64-bit addresses, offsets and signed integers use decimal strings. Bytes use Base64. Boolean `false` is a valid value. The CLI exports reports but cannot import them for merging.

## Request options

Queries default to kernel-image scope, all applicable providers and one independent evidence family. An explicit `providers` list cannot be empty.

| Input or capability | Request fields |
|---|---|
| Raw or sysfs BTF | Set `target` to `aarch64_le` or `aarch64_be`. |
| Saved kallsyms | Specify `addressSpace`. |
| Initialized objects in an Image or boot image | Set `textImageOffset` as a decimal string. |
| Code | Supply `codeRules.rules`. The 1.1.0 built-in catalog is empty even with `includeBuiltins` enabled. |

See [input limits](../reference/inputs.md) and [sample rules](../../samples/code-rules/README.md). The examples target Android 5.10 ARM64 only and have not been widely validated.

Device-tree queries reference a top-level view ID, for example this request fragment:

```json
{"views": [{"id": "active", "kind": "overlay",
  "baseChild": {"source": "base", "childIndex": 1},
  "overlays": [{"source": "overlays", "childIndex": 0}]}]}
```

Declare `base` and `overlays` in sources. Overlay order is significant. ELF children use `source`, `elfOffset`, and `elfTotalSize`, with decimal strings for the last two fields, instead of `childIndex`. A missing child never selects the first tree as a fallback.

Custom `codeRules.rules` contain frozen AST nodes, with tags such as `pattern.exists`, `pattern.returns`, and `expression.load`. Offset variables are referenced by name; constant `bits` are signed 64-bit decimal strings. Java/Kotlin lambdas are not serialized; the [DSL](code-rules.md) remains an authoring surface for this AST. Generated `request.schema.json` and `report.schema.json` are packaged at the CLI JAR root and available under `cli/build/generated/resources/schema/`. The codec and Java constructors additionally validate references, budgets and semantics.

## Optional selection, disabled by default

<details>
<summary>Equivalent Java calls</summary>

```java
var raw = report.result(query);            // Existing semantics
var normal = report.output(query);         // Same as output(query, false)
var chosen = report.output(query, true);   // Explicit opt-in
if (chosen.outputUsable()) {
    var value = chosen.selectedCandidate().orElseThrow().value();
}
```

</details>

The CLI switch is `--auto-select`. Original `FactState`, completeness, policy satisfaction and `usable()` remain unchanged. The separate output state `CONFLICT_WITH_USABLE_VALUE` means that selection permits a value while the raw report still has a conflict.

Policy `independent-evidence-v1` first qualifies evidence, then uses the existing independence owner to group it. Reused physical proof, repeated helpers and changed labels add no votes. A group containing different values is mixed and supports neither value. Every evidence family has equal total weight. Agreement is the mean of each family's support fraction, returned as an exact fraction, **not a probability of correctness**.

| Situation | Decision |
|---|---|
| Already usable | Preserve the original value |
| One value plus explained gaps | Missing paths are abstentions; promotion requires at least two independent qualified supports and the original policy |
| Distinct values | A unique leader needs at least three support groups, agreement at least 3/4, support minus opposition and mixed groups at least two, and the original policy |
| Tie, open analysis, truncation, damage or dependency conflict | Do not promote |

Within one family, `v,v,gap,gap` has agreement 1 and path coverage 2/4. `v,v,w,gap` has a real conflict and agreement 2/3, which fails the conflict gate. `v,v,v,w,gap` may select v while retaining w and the raw conflict.

A missing symbol does not establish that inlining or optimization caused it. Since 1.1.0, a voting Code observation must have complete coverage or qualified local support. A partial Any result without such support is not repaired by other votes; see the [Code evidence contract](../reference/code-rules.md#evidence). Incomplete non-Code reports without local closure evidence also abstain conservatively. The explanation retains groups, per-candidate/per-family statistics, coverage routes, excluded evidence and blockers.

## Files, failures and limits

The CLI locates embedded kallsyms during analysis only when a query or dependency requires symbols. Input preparation failures take precedence. A read failure during discovery has phase `analysis`.

Bind every declared ID, including unused ones. The CLI selects inputs from the queries and their dependencies before opening any input files. An unused path may be missing. A missing selected file still fails the call. The normalized request keeps all IDs, while `preparation` lists only actual attempts. With no selected inputs, the CLI creates no snapshot directory.

Each selected ID requires a regular file and gets its own private snapshot through EOF, even when two IDs refer to the same path. Snapshot capture has no per-source or per-invocation byte quota; disk and I/O failures remain explicit, and cancellation and cleanup semantics are unchanged. Requests are limited to 8 MiB UTF-8, depth 64, 64 KiB per string, 64 sources and 1024 queries. Unknown fields/revisions, duplicate keys and invalid references are rejected.

The output target is opened directly with `CREATE_NEW`: existing files, symbolic links and concurrently created targets are never overwritten. Report writing starts after execution and input cleanup complete. No temporary report or hard link is created. The target is visible while writing; failure, cancellation or process termination may leave a partial file, which CLI does not delete automatically. `--output -` writes directly to caller-owned stdout, flushes it and leaves it open; diagnostics go to stderr. Output errors do not reopen the target, overwrite written bytes or append a second failure JSON document.

| Exit | Meaning |
|---|---|
| 0 | Complete document written; all query outputs usable, including explicitly selected conflicts |
| 1 | Complete document written; at least one output unusable |
| 2 | Invalid arguments, document or bindings |
| 3 | Hard failure, I/O, output or cleanup failure |
| 130 | Calling-thread cancellation; OS signal exit status remains JVM/OS-owned |

When writable, hard failures use `terminal: "failed"` with named phase/reason/detail and no fabricated FactReport. The CLI does not fetch proc/sysfs/network inputs or publish Maven artifacts.

## Code node extensions since 1.1.0

The 1.1.0 downloads above include capture, explicit-address, atomic and memory-domain nodes. Consult [Code node tags and fields](../reference/code-rules.md#wire) when writing requests. Model construction constraints and serialized-field checks are separate validation layers.

Run the local CLI using [your first rule](../tutorials/first-code-rule.md). For each request below, supply an image and symbol map containing the relevant functions.

- [Addresses and events](../../samples/code-rules/requests/address-relations.json) — `bpf_get_current_comm`, `queue_me`, `show_state_filter`
- [Capture and condition](../../samples/code-rules/requests/captured-value.json) — `get_task_cred`
- [Atomic attempt](../../samples/code-rules/requests/atomic-event.json) — `lock_attempt`
