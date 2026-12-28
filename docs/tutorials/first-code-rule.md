# Your first Code rule: recover a member offset

**English** · [简体中文](first-code-rule_ZH.md)

[Documentation](../README.md) · [Rule guide](../guides/code-rules.md) · [API](../reference/api.md)

Run from the repository root with the project JVM build prerequisites, a POSIX shell and Python 3. You will create a synthetic 512-byte ARM64 Image in a temporary directory. No device is needed.

## Turn a known relation into a rule

Suppose the function reduces to `return p->prio - 100;`. Its first argument `p` points to the object and the member is 32 bits wide. We know the constant 100 and want the byte displacement of the member from `p`.

```text
MemberOffset(task_struct.prio, output=prio)
└── Returns(scope=task_prio, root=Argument(0))
    └── ReturnCase(ALWAYS)
        └── Subtract
            ├── Load(U32, OffsetVariable("prio"))
            └── Constant(U32, 100)
```

Open the [complete request](../../samples/code-rules/requests/first-prio.json). `pattern.returns` requires one offset across all feasible normal returns. The `offset` and `output` fields name the same variable, `prio`. The query requests only that field and restricts the provider to Code.

## Run the query and read the offset

```sh
./gradlew :cli:installDist
work=$(mktemp -d)
python3 - "$work" <<'PYTHON'
import struct, sys
from pathlib import Path
work = Path(sys.argv[1])
image = bytearray(512)
struct.pack_into("<Q", image, 16, len(image))
struct.pack_into("<I", image, 56, 0x644d5241)
# ldr w0, [x0, #48] / sub w0, w0, #100 / ret
struct.pack_into("<III", image, 256, 0xb9403000, 0x51019000, 0xd65f03c0)
(work / "Image").write_bytes(image)
(work / "System.map").write_text("0000000000001000 T _text\n0000000000001100 T task_prio\n")
PYTHON
status=0
cli/build/install/kse/bin/kse extract \
  --request samples/code-rules/requests/first-prio.json \
  --input kernel="$work/Image" --input symbols="$work/System.map" \
  --output "$work/report.json" || status=$?
printf 'CLI exit %s\n' "$status"
python3 - "$work/report.json" <<'PYTHON'
import json, sys
with open(sys.argv[1]) as stream:
    report = json.load(stream)
if report["terminal"] != "completed":
    raise SystemExit(report["terminal"])
nodes = {item["id"]: item for item in report["nodes"]}
def resolve(link):
    return nodes[link["ref"]]
output = resolve(report["outputs"][0])
raw = resolve(output["rawResult"])
print(raw["state"], raw["complete"], output["outputUsable"])
if output["outputUsable"]:
    print(resolve(resolve(output["selectedCandidate"])["value"])["value"])
PYTHON
```

The CLI exits with 0. Expect `value True True` followed by `48`. The symbol map places `task_prio` at `0x100` past `_text`, so the function starts at byte 256. The first instruction supplies the displacement 48. Replace `0xb9403000` with `0xb9403400` and repeat from the temporary directory step to obtain 52.

Keep only `_text` in `System.map` and run again with a fresh output filename. The CLI exits with 1. The output is `no_candidate True False`. Coverage is complete but no offset is available. Do not substitute zero.

<a id="local"></a>
## What if the function reads another field first?

Run the [comparison sample](../../samples/code-rules/compare-prio.py) from the repository root with the CLI you just built. Each case lists the exit code, state, coverage, output usability and selected offset. Indented lines show candidates, policy decisions and `rule label@image byte position`. In the first case, 256 locates the instruction and 72 is the candidate member offset.

```sh
python3 samples/code-rules/compare-prio.py
```

The first three cases add an unrelated read at the start of the function. The return value still depends on the field at offset 48.

```asm
ldr w8, [x0, #72]
ldr w0, [x0, #48]
sub w0, w0, #100
ret
```

```text
case       exit  state         complete  usable  output
load          0  value         yes       yes         72
  candidate 72  policy met    task_prio@256
subtract      0  value         yes       yes         48
  candidate 48  policy met    task_prio@260
return        0  value         yes       yes         48
  candidate 48  policy met    task_prio@260
```

**The first case selects the wrong field.** The `load` rule only asks for a 32-bit read through argument 0. Offset 72 qualifies. Naming the variable `prio` adds no constraint. The `subtract` rule requires the read to feed a subtraction by 100. The `return` rule also requires that relation at every normal return. Both find 48 here.

`outputUsable=true` means the result meets the requested rules and policy. To check whether your rule identifies the intended field, introduce a competing read as above. See [choosing constraints from source](../guides/code-rules.md#derive).

## Distinguish a mismatch from an unfinished check

In the next cases one branch still returns the subtraction above. What we can conclude depends on the other branch.

| Case | Other branch | Result | Explanation |
|---|---|---|---|
| `mismatch` | Returns directly | `no_candidate`, `complete=True` | `code.no_match` confirms a normal return violates the relation |
| `unknown` | Attempts an exclusive store before returning | `no_candidate`, `complete=False` | `code.exclusive_monitor_unproven` leaves the monitor state unresolved and the all-return check unfinished |
| `local` | Same as `unknown` | `value`, `complete=False` | Asking for the local subtraction yields a usable 48. The other return remains unresolved |

Finally, `shared` and `distinct` isolate independence using functions that read just one field. Both require two groups. In `shared` both branches converge on one load and candidate 48 fails the policy. In `distinct` each branch has its own load and the candidate passes. See [cross-checking functions](../guides/code-rules.md#callers) for missing sources and conflicts in the last four cases.
